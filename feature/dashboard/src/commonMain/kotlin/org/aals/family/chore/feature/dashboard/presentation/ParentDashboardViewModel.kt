package org.aals.family.chore.feature.dashboard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.child_pin_set_success
import familychore.core.generated.resources.chore_create_failed
import familychore.core.generated.resources.chore_image_update_failed
import familychore.core.generated.resources.chore_image_updated_success
import familychore.core.generated.resources.dashboard_load_failed_error
import familychore.core.generated.resources.member_pin_change_success
import familychore.core.generated.resources.picture_updated_success
import familychore.core.generated.resources.time_window_invalid_error
import familychore.core.generated.resources.due_date_past_error
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.PairingToken
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.usecase.SyncFamilyUseCase
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.getOrElse
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.util.isDateInPast
import org.aals.family.chore.core.domain.util.parseDateToEpochMillis
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.usecase.chorePointsTransaction
import org.aals.family.chore.core.domain.usecase.isMissed
import org.aals.family.chore.core.domain.usecase.isWindowOver
import org.aals.family.chore.core.domain.usecase.missedFrom
import org.aals.family.chore.core.domain.util.toMinutesOfDay
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentOverviewRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTabRoute
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase

/**
 * Parent dashboard: overview, task management, behavior points, rewards, approvals, family management
 * (members, PINs, invites), profile pictures and chore images.
 */
class ParentDashboardViewModel(
    authRepository: AuthRepository,
    transactionRepository: TransactionRepository,
    choreRepository: ChoreRepository,
    rewardRepository: RewardRepository,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    connectivityRepository: ConnectivityRepository,
    choreGenerationUseCase: ChoreGenerationUseCase,
    appPreferences: AppPreferencesRepository,
    private val profilePictureRepository: ProfilePictureRepository,
    private val behaviorRepository: BehaviorRepository,
    hardwareAvailabilityRepository: HardwareAvailabilityRepository,
    filterChoresForUser: FilterChoresForUserUseCase,
    pendingCounts: PendingCountsUseCase,
    syncFamily: SyncFamilyUseCase,
    logger: Logger,
    timeProvider: TimeProvider,
) : BaseDashboardViewModel<ParentRoleState>(
    expectedRole = UserRole.PARENT,
    authRepository = authRepository,
    transactionRepository = transactionRepository,
    choreRepository = choreRepository,
    rewardRepository = rewardRepository,
    observeConnectivityUseCase = observeConnectivityUseCase,
    connectivityRepository = connectivityRepository,
    choreGenerationUseCase = choreGenerationUseCase,
    appPreferences = appPreferences,
    hardwareAvailabilityRepository = hardwareAvailabilityRepository,
    filterChoresForUser = filterChoresForUser,
    pendingCounts = pendingCounts,
    syncFamily = syncFamily,
    logger = logger,
    timeProvider = timeProvider,
) {

    // Before init: loading the dashboard already uses it.
    private var missedJob: Job? = null
    private var inviteJob: Job? = null
    private val behaviorHandler = ParentBehaviorHandler(
        behaviorRepository = behaviorRepository,
        transactionRepository = transactionRepository,
        timeProvider = timeProvider,
        logger = logger,
        scope = { viewModelScope },
        current = { currentSuccess() },
        update = { change -> updateRole(change) },
        showMessage = { _events.send(DashboardEvent.ShowMessage(it)) },
    )
    private val rewardHandler = ParentRewardHandler(
        rewardRepository = rewardRepository,
        timeProvider = timeProvider,
        logger = logger,
        scope = { viewModelScope },
        current = { currentSuccess() },
        update = { change -> updateRole(change) },
        showMessage = { _events.send(DashboardEvent.ShowMessage(it)) },
        resync = { syncAfterChange(it) },
    )

    init {
        startDashboard()
    }

    override fun initialRole(user: User, familyMembers: List<User>, previous: ParentRoleState?): ParentRoleState =
        ParentRoleState(
            selectedAssigneeId = selectAssignee(previous?.selectedAssigneeId, familyMembers),
            behaviorChildId = behaviorHandler.selectChild(previous?.behaviorChildId, familyMembers),
            behaviorItems = previous?.behaviorItems ?: emptyList(),
            behaviorListStatus = previous?.behaviorListStatus ?: ListStatus.NOT_LOADED,
            isManagingBehaviors = previous?.isManagingBehaviors ?: false,
            behaviorDialog = previous?.behaviorDialog ?: BehaviorDialogState.Closed,
            addChore = previous?.addChore ?: AddChoreState.Closed,
            addMemberForm = previous?.addMemberForm ?: AddMemberFormState(),
            inviteQrContent = previous?.inviteQrContent,
            pinDialog = previous?.pinDialog ?: PinDialogState.Closed,
            memberPictures = previous?.memberPictures ?: emptyMap(),
            rewardDialog = previous?.rewardDialog ?: RewardDialogState.Closed,
            decidingRequestIds = previous?.decidingRequestIds ?: emptySet(),
        )

    /** The child new chores go to, never a parent; null while the family has no child. */
    private fun selectAssignee(previousId: String?, familyMembers: List<User>): String? {
        // An empty list means the members could not be loaded: keep the choice.
        if (familyMembers.isEmpty()) return previousId
        val children = familyMembers.filter { it.role == UserRole.CHILD }
        return (children.find { it.id == previousId } ?: children.firstOrNull())?.id
    }

    override fun defaultTab(): DashboardTabRoute = ParentOverviewRoute

    override fun isTabAllowed(tab: DashboardTabRoute): Boolean = tab is ParentTabRoute

    override fun onDashboardLoaded() {
        // Refresh local profile pictures (local-only, not on the server model)
        loadMemberPictures()
    }

    override fun CoroutineScope.observeRoleData(user: User) {
        behaviorRepository.getBehaviors(user.familyId)
            .onEach { items -> updateRole { it.copy(behaviorItems = items) } }
            .launchIn(this)
        behaviorRepository.getListStatus(user.familyId)
            .onEach { status -> updateRole { it.copy(behaviorListStatus = status) } }
            .launchIn(this)
    }

    override fun onMembersChanged(familyMembers: List<User>) = updateRole {
        it.copy(
            selectedAssigneeId = selectAssignee(it.selectedAssigneeId, familyMembers),
            behaviorChildId = behaviorHandler.selectChild(it.behaviorChildId, familyMembers),
        )
    }

    override suspend fun onRemoteBehaviorsChanged(familyId: String) = behaviorHandler.sync(familyId)

    override suspend fun onSyncFailed(familyId: String) = behaviorHandler.syncIfNeverTried(familyId)

    override fun onChoresShown() {
        val now = timeProvider.now()
        val missedFrom = currentSuccess()?.shared?.chores.orEmpty()
            .mapNotNull { chore -> chore.missedFrom()?.let { chore.id to it } }
        updateRole { it.copy(missedChoreIds = missedFrom.filter { (_, from) -> from <= now }.map { (id, _) -> id }.toSet()) }
        refreshMissedAt(missedFrom.map { (_, from) -> from }.filter { it > now }.minOrNull(), now)
    }

    /** Runs [onChoresShown] again when the next open window ends, as no chore changes then. */
    private fun refreshMissedAt(next: Long?, now: Long) {
        missedJob?.cancel()
        missedJob = next?.let {
            viewModelScope.launch {
                delay(minOf(it - now, MAX_MISSED_WAIT_MS))
                onChoresShown()
            }
        }
    }

    override fun handleParentAction(action: ParentDashboardAction) {
        when (action) {
            is DashboardAction.SelectAssignee -> {
                updateRole { it.copy(selectedAssigneeId = action.userId) }
                updateAddChoreForm { it.copy(assigneeError = null) }
            }
            is BehaviorAction -> behaviorHandler.handle(action)
            is RewardAction -> rewardHandler.handle(action)
            DashboardAction.OpenAddChore -> updateRole {
                if (it.addChore is AddChoreState.Closed) it.copy(addChore = AddChoreState.Open()) else it
            }
            DashboardAction.DismissAddChore -> dismissAddChore()
            DashboardAction.CreateChore -> createChore()
            is DashboardAction.ApproveChore -> approveChore(action.choreId)
            is DashboardAction.DeclineChore -> declineChore(action.choreId)
            is DashboardAction.ApplyPenalty -> decideMissedChore(action.choreId, "apply penalty", ChoreStatus.REJECTED)
            is DashboardAction.ExcuseChore -> decideMissedChore(action.choreId, "excuse", ChoreStatus.EXCUSED)
            is DashboardAction.OnChoreNameChange -> updateAddChoreForm { it.copy(name = action.name, nameError = null) }
            is DashboardAction.OnChorePointsChange -> updateAddChoreForm { it.copy(points = action.points, pointsError = null) }
            is DashboardAction.OnChoreRecurrenceChange -> updateAddChoreForm { it.withRecurrence(action.recurrence) }
            is DashboardAction.OnChoreDueDateChange -> updateAddChoreForm {
                it.copy(dueDate = action.date, dueDateError = validateDueDate(action.date))
            }
            is DashboardAction.OnChoreActiveDayToggle -> updateAddChoreForm {
                val day = action.dayNumber
                it.copy(activeDays = if (day in it.activeDays) it.activeDays - day else it.activeDays + day, activeDaysError = null)
            }
            is DashboardAction.OnChoreWindowStartChange -> updateAddChoreForm {
                it.copy(activeWindowStart = action.time, timeWindowError = validateTimeWindow(action.time, it.activeWindowEnd))
            }
            is DashboardAction.OnChoreWindowEndChange -> updateAddChoreForm {
                it.copy(activeWindowEnd = action.time, timeWindowError = validateTimeWindow(it.activeWindowStart, action.time))
            }
            is DashboardAction.OnChorePenaltyChange -> updateAddChoreForm { it.copy(penalty = action.penalty, penaltyError = null) }
            is DashboardAction.OnChoreRequiresPhotoProofToggle -> updateAddChoreForm { it.copy(requiresPhotoProof = action.required) }
            is DashboardAction.OnMemberNicknameChange -> {
                updateRole { it.copy(addMemberForm = it.addMemberForm.copy(nickname = action.nickname, nicknameError = null)) }
            }
            is DashboardAction.ChangeNewMemberRole -> {
                updateRole { it.copy(addMemberForm = it.addMemberForm.copy(role = action.role)) }
            }
            is DashboardAction.OnNewMemberPinChange -> {
                updateRole { it.copy(addMemberForm = it.addMemberForm.copy(pin = action.pin, pinError = null)) }
            }
            is DashboardAction.AddMember -> addMember(action.nickname, action.role, action.pin)
            is DashboardAction.UpdateUserPinRequirement -> {
                if (action.requiresPin) {
                    // Enabling PIN requirement for a child -> prompt to set a PIN first
                    openPinDialog(action.userId, PinDialogMode.SET_UP)
                } else {
                    updateUserPinRequirement(action.userId, false)
                }
            }
            is DashboardAction.ChangeMemberPin -> openPinDialog(action.userId, PinDialogMode.CHANGE)
            is DashboardAction.OnPinSetupDraftChange -> updatePinDialog { it.copy(draft = action.pin, error = null) }
            DashboardAction.TogglePinSetupVisibility -> updatePinDialog { it.copy(isPinVisible = !it.isPinVisible) }
            DashboardAction.ConfirmChildPinSetup -> confirmPinDialog()
            DashboardAction.DismissChildPinSetup -> updateRole { it.copy(pinDialog = PinDialogState.Closed) }
            is DashboardAction.ShowInviteQr -> showInviteQr(
                userId = action.userId,
                role = (_state.value as? DashboardState.Success)?.shared?.familyMembers
                    ?.find { it.id == action.userId }?.role
            )
            DashboardAction.DismissInviteQr -> closeInviteQr()
            is DashboardAction.ShowPictureSourceDialog -> openPictureSourceDialog(action.userId)
            DashboardAction.DismissPictureSourceDialog -> updateRole {
                it.copy(pictureTarget = null, showPresetPicker = false)
            }
            DashboardAction.ShowPresetPicker -> updateRole {
                it.copy(showPresetPicker = true)
            }
            DashboardAction.DismissPresetPicker -> updateRole {
                it.copy(showPresetPicker = false)
            }
            is DashboardAction.SelectPresetAvatar -> savePresetAvatar(action.userId, action.preset)
            is DashboardAction.OnPickedImage -> savePickedImage(action.userId, action.imageBytes)
            is DashboardAction.ShowChoreImageSourceDialog -> openChoreImageSourceDialog(action.choreId)
            DashboardAction.DismissChoreImageSourceDialog -> updateRole {
                it.copy(choreImageTarget = null, showChorePresetPicker = false)
            }
            DashboardAction.ShowChorePresetPicker -> updateRole {
                it.copy(showChorePresetPicker = true)
            }
            DashboardAction.DismissChorePresetPicker -> updateRole {
                it.copy(showChorePresetPicker = false)
            }
            is DashboardAction.SelectChorePreset -> {
                if (action.choreId == NEW_CHORE_ID) {
                    setDraftPicture(iconName = "bundled:" + action.preset.removePrefix("bundled:"))
                } else {
                    saveChorePreset(action.choreId, action.preset)
                }
            }
            is DashboardAction.OnChoreImagePicked -> {
                if (action.choreId == NEW_CHORE_ID) {
                    viewModelScope.launch {
                        choreRepository.saveTempChoreImage(action.imageBytes)
                            .onSuccess { tempPath -> setDraftPicture(tempImagePath = tempPath) }
                            .onFailure {
                                updateRole { it.copy(choreImageTarget = null) }
                            }
                    }
                } else {
                    saveChoreImage(action.choreId, action.imageBytes)
                }
            }
            is DashboardAction.ClearChoreImage -> {
                if (action.choreId == NEW_CHORE_ID) {
                    setDraftPicture()
                } else {
                    saveChorePreset(action.choreId, "")
                }
            }
        }
    }

    /** The open Add Chore form, or null when it is closed or being saved. */
    private fun editableAddChore(): AddChoreState.Open? =
        (currentSuccess()?.role?.addChore as? AddChoreState.Open)?.takeIf { !it.isSaving }

    /** Edits the open Add Chore form; ignored while it is closed or being saved. */
    private fun updateAddChoreForm(update: (AddChoreFormState) -> AddChoreFormState) {
        updateRole {
            val open = it.addChore as? AddChoreState.Open
            if (open == null || open.isSaving) it
            else it.copy(addChore = open.copy(form = update(open.form), submitError = null))
        }
    }

    /** Replaces the draft picture (a preset, a temp file or none) and deletes a temp file that is no longer used. */
    private fun setDraftPicture(iconName: String? = null, tempImagePath: String? = null) {
        val open = editableAddChore()
        val unused = if (open == null) tempImagePath else open.form.tempImagePath?.takeIf { it != tempImagePath }
        updateAddChoreForm { it.copy(iconName = iconName, tempImagePath = tempImagePath) }
        updateRole { it.copy(choreImageTarget = null, showChorePresetPicker = false) }
        if (unused != null) viewModelScope.launch { choreRepository.clearTempChoreImage(unused) }
    }

    private fun dismissAddChore() {
        val open = editableAddChore() ?: return
        updateRole { it.copy(addChore = AddChoreState.Closed) }
        open.form.tempImagePath?.let { path ->
            viewModelScope.launch { choreRepository.clearTempChoreImage(path) }
        }
    }

    /** Clears the fields the new type does not show, so a hidden value is never saved or blocks saving. */
    private fun AddChoreFormState.withRecurrence(recurrence: Recurrence): AddChoreFormState {
        val weekly = recurrence == Recurrence.WEEKLY
        val custom = recurrence == Recurrence.CUSTOM
        return copy(
            recurrence = recurrence,
            activeDays = if (weekly) activeDays else emptySet(),
            activeDaysError = activeDaysError.takeIf { weekly },
            dueDate = if (custom) dueDate else "",
            dueDateError = dueDateError.takeIf { custom },
            activeWindowStart = if (custom) activeWindowStart else "",
            activeWindowEnd = if (custom) activeWindowEnd else "",
            timeWindowError = timeWindowError.takeIf { custom },
            penalty = if (custom) penalty else "0",
            penaltyError = penaltyError.takeIf { custom },
        )
    }

    private fun openPictureSourceDialog(userId: String) {
        val target = (_state.value as? DashboardState.Success)
            ?.shared?.familyMembers?.find { it.id == userId }
        if (target != null) {
            updateRole { it.copy(pictureTarget = target, showPresetPicker = false, isSavingPicture = false) }
        }
    }

    private fun savePresetAvatar(userId: String, preset: String) {
        viewModelScope.launch {
            updateRole { it.copy(isSavingPicture = true) }
            profilePictureRepository.savePreset(userId, preset)
                .onSuccess {
                    updateRole {
                        it.copy(
                            pictureTarget = null,
                            showPresetPicker = false,
                            isSavingPicture = false,
                        )
                    }
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.picture_updated_success)))
                    loadMemberPictures()
                }
                .onFailure { e ->
                    logger.e { "Failed to save preset avatar for $userId: $e" }
                    updateRole { it.copy(isSavingPicture = false) }
                }
        }
    }

    private fun savePickedImage(userId: String, imageBytes: ByteArray) {
        viewModelScope.launch {
            updateShared { it.copy(showCameraCapture = false) }
            updateRole { it.copy(isSavingPicture = true) }
            profilePictureRepository.saveCustomPicture(userId, imageBytes)
                .onSuccess {
                    updateRole {
                        it.copy(
                            pictureTarget = null,
                            showPresetPicker = false,
                            isSavingPicture = false,
                        )
                    }
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.picture_updated_success)))
                    loadMemberPictures()
                }
                .onFailure { e ->
                    logger.e { "Failed to save picked image for $userId: $e" }
                    updateRole { it.copy(isSavingPicture = false) }
                }
        }
    }

    private fun loadMemberPictures() {
        val members = (_state.value as? DashboardState.Success)?.shared?.familyMembers ?: return
        viewModelScope.launch {
            val pictures = mutableMapOf<String, String>()
            members.forEach { member ->
                profilePictureRepository.getProfilePicture(member.id)?.let { path ->
                    pictures[member.id] = path
                }
            }
            updateRole { it.copy(memberPictures = pictures) }
        }
    }

    private fun openChoreImageSourceDialog(choreId: String) {
        val exists = (choreId == NEW_CHORE_ID && editableAddChore() != null) || ((_state.value as? DashboardState.Success)?.shared?.chores?.any { it.id == choreId } ?: false)
        if (exists) {
            updateRole { it.copy(choreImageTarget = choreId, showChorePresetPicker = false, isSavingChoreImage = false) }
        }
    }

    private fun saveChorePreset(choreId: String, preset: String) {
        val familyId = (_state.value as? DashboardState.Success)?.shared?.user?.familyId ?: return
        val cleanPreset = preset.removePrefix("bundled:")
        viewModelScope.launch {
            updateRole { it.copy(isSavingChoreImage = true) }
            choreRepository.saveChoreImagePreset(familyId, choreId, cleanPreset)
                .onSuccess {
                    updateRole {
                        it.copy(
                            choreImageTarget = null,
                            showChorePresetPicker = false,
                            isSavingChoreImage = false,
                        )
                    }
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.chore_image_updated_success)))
                }
                .onFailure { e ->
                    logger.e { "Failed to save preset image for chore $choreId: $e" }
                    updateRole { it.copy(isSavingChoreImage = false) }
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.chore_image_update_failed)))
                }
        }
    }

    private fun saveChoreImage(choreId: String, imageBytes: ByteArray) {
        val familyId = (_state.value as? DashboardState.Success)?.shared?.user?.familyId ?: return
        viewModelScope.launch {
            updateRole { it.copy(isSavingChoreImage = true) }
            choreRepository.saveChoreImage(familyId, choreId, imageBytes)
                .onSuccess {
                    updateRole {
                        it.copy(
                            choreImageTarget = null,
                            showChorePresetPicker = false,
                            isSavingChoreImage = false,
                        )
                    }
                    _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.chore_image_updated_success)))
                }
                .onFailure { e ->
                    logger.e { "Failed to save chore image for chore $choreId: $e" }
                    updateRole { it.copy(isSavingChoreImage = false) }
                }
        }
    }

    private fun addMember(nickname: String, role: UserRole, pin: String?) {
        // Reachability is enforced by the onAction gate (changesServerData).
        val currentState = _state.value as? DashboardState.Success ?: return
        val error = AuthValidator.validateNickname(nickname)
        if (error != null) {
            updateRole { it.copy(addMemberForm = it.addMemberForm.copy(nicknameError = error.toUiText())) }
            return
        }

        // For Parent, PIN is mandatory and must be valid
        if (role == UserRole.PARENT && pin.isNullOrBlank()) {
            updateRole {
                it.copy(addMemberForm = it.addMemberForm.copy(pinError = AuthValidator.validatePin("")?.toUiText()))
            }
            return
        }

        if (!pin.isNullOrBlank()) {
            val pinError = AuthValidator.validatePin(pin)
            if (pinError != null) {
                updateRole { it.copy(addMemberForm = it.addMemberForm.copy(pinError = pinError.toUiText())) }
                return
            }
        }

        val requiresPin = role == UserRole.PARENT || !pin.isNullOrBlank()

        viewModelScope.launch {
            updateRole { it.copy(addMemberForm = it.addMemberForm.copy(isAdding = true)) }
            authRepository.addFamilyMember(currentState.shared.user.familyId, nickname, role, pin, requiresPin)
                .onSuccess { newUser ->
                    updateRole { it.copy(addMemberForm = it.addMemberForm.copy(isAdding = false, nickname = "", pin = "", pinError = null, nicknameError = null)) }
                    loadDashboardData(isRefreshing = true) // Refresh members
                    if (currentState.shared.canInvite) {
                        showInviteQr(newUser.id, newUser.role) // member list is still stale here
                    }
                }
                .onFailure { e ->
                    logger.e { "Failed to add member: $e" }
                    updateRole { it.copy(addMemberForm = it.addMemberForm.copy(isAdding = false)) }
                }
        }
    }

    private fun updateUserPinRequirement(userId: String, requiresPin: Boolean) {
        viewModelScope.launch {
            authRepository.updateUserPinRequirement(userId, requiresPin)
                .onSuccess {
                    loadDashboardData(isRefreshing = true)
                }
                .onFailure { e ->
                    logger.e { "Failed to update PIN requirement: $e" }
                }
        }
    }

    private fun openPinDialog(userId: String, mode: PinDialogMode) {
        val target = currentSuccess()?.shared?.familyMembers?.find { it.id == userId } ?: return
        updateRole { it.copy(pinDialog = PinDialogState.Open(target, mode)) }
    }

    /** Changes the open dialog. With [userId] only that member's, so a late answer never lands on another one. */
    private fun updatePinDialog(userId: String? = null, change: (PinDialogState.Open) -> PinDialogState) {
        updateRole { role ->
            val dialog = role.pinDialog as? PinDialogState.Open
            if (dialog == null || (userId != null && dialog.target.id != userId)) role else role.copy(pinDialog = change(dialog))
        }
    }

    private fun confirmPinDialog() {
        val dialog = currentSuccess()?.role?.pinDialog as? PinDialogState.Open ?: return
        if (dialog.isSaving) return
        val validationError = AuthValidator.validatePin(dialog.draft)
        if (validationError != null) {
            updatePinDialog { it.copy(error = validationError.toUiText()) }
            return
        }

        val userId = dialog.target.id
        updatePinDialog { it.copy(error = null, isSaving = true) }
        viewModelScope.launch {
            authRepository.setupPin(userId, dialog.draft)
                .onSuccess {
                    when (dialog.mode) {
                        PinDialogMode.SET_UP -> enablePinRequirement(userId)
                        PinDialogMode.CHANGE -> onPinChanged(userId)
                    }
                }
                .onFailure { e ->
                    logger.e { "Failed to set PIN for $userId: $e" }
                    updatePinDialog(userId) { it.copy(error = e.toUiText(), isSaving = false) }
                }
        }
    }

    private suspend fun enablePinRequirement(userId: String) {
        authRepository.updateUserPinRequirement(userId, true)
            .onSuccess {
                updatePinDialog(userId) { PinDialogState.Closed }
                _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.child_pin_set_success)))
                loadDashboardData(isRefreshing = true)
            }
            .onFailure { e ->
                logger.e { "Failed to enable PIN requirement for $userId: $e" }
                updatePinDialog(userId) { it.copy(error = e.toUiText(), isSaving = false) }
            }
    }

    /** Direct PIN override (admin reset / change). Does not touch requiresPin. */
    private suspend fun onPinChanged(userId: String) {
        val shared = currentSuccess()?.shared
        updatePinDialog(userId) { PinDialogState.Closed }
        loadDashboardData(isRefreshing = true)
        if (shared?.user?.id == userId) {
            // Security: force re-auth with the new PIN via User Selection
            _events.send(DashboardEvent.Logout(isServerOnline = shared.isServerReachable, familyId = shared.user.familyId))
        } else {
            _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.member_pin_change_success)))
        }
    }

    private fun showInviteQr(userId: String?, role: UserRole?) {
        val currentState = _state.value as? DashboardState.Success ?: return
        // Single-device mode has no server to pair with. Reachability is enforced by the onAction gate.
        if (!currentState.shared.canInvite) return

        val familyId = currentState.shared.user.familyId
        inviteJob?.cancel()
        inviteJob = viewModelScope.launch {
            var token = showNewInvite(familyId, userId, role) ?: return@launch
            while (true) {
                delay(INVITE_CHECK_MS)
                // The screen collects the state only while it is visible: no new codes in the background.
                _state.subscriptionCount.first { it > 0 }
                // A failed reload dropped the QR: a new code must not open it again by itself.
                if (currentSuccess()?.role?.inviteQrContent == null) return@launch
                val answer = authRepository.getInviteStatus(familyId, token)
                // No answer: the server may be back at the next check.
                when ((answer as? Result.Success)?.data) {
                    InviteStatus.USED -> {
                        logger.i { "Invite used; closing its QR code" }
                        closeInviteQr()
                    }
                    InviteStatus.EXPIRED -> token = showNewInvite(familyId, userId, role) ?: token
                    InviteStatus.ACTIVE, null -> Unit
                }
            }
        }
    }

    /** Shows the QR of a new code and returns the code; null, with the screen unchanged, if the server gave none. */
    private suspend fun showNewInvite(familyId: String, userId: String?, role: UserRole?): String? =
        when (val created = authRepository.generatePairingToken(familyId)) {
            is Result.Success -> {
                val pairingToken = PairingToken(
                    token = created.data,
                    serverIp = appPreferences.getServerUrl() ?: "",
                    familyId = familyId,
                    userId = userId,
                    familyName = "", // Set in pairing token generation on server or handled by UI
                    role = role
                )
                updateRole { it.copy(inviteQrContent = Json.encodeToString(pairingToken)) }
                created.data
            }
            is Result.Error -> {
                logger.e { "Failed to generate pairing token: ${created.error}" }
                null
            }
        }

    private fun closeInviteQr() {
        inviteJob?.cancel()
        updateRole { it.copy(inviteQrContent = null) }
    }

    private fun validateDueDate(date: String): UiText? =
        if (date.isNotBlank() && isDateInPast(date, timeProvider.now())) {
            UiText.StringResource(Res.string.due_date_past_error)
        } else null

    private fun validateTimeWindow(startStr: String, endStr: String): UiText? {
        val startMin = startStr.toMinutesOfDay()
        val endMin = endStr.toMinutesOfDay()
        if (startMin != null && endMin != null && endMin <= startMin) {
            return UiText.StringResource(Res.string.time_window_invalid_error)
        }
        return null
    }

    private fun createChore() {
        val currentState = currentSuccess() ?: return
        val open = editableAddChore() ?: return // also a second tap while saving
        val assigneeId = currentState.role.selectedAssigneeId
        val form = open.form.copy(
            nameError = ChoreValidator.validateName(open.form.name)?.toUiText(),
            pointsError = ChoreValidator.validatePoints(open.form.points)?.toUiText(),
            assigneeError = ChoreValidator.validateAssignee(assigneeId)?.toUiText(),
            activeDaysError = ChoreValidator.validateActiveDays(open.form.recurrence, open.form.activeDays)?.toUiText(),
            timeWindowError = validateTimeWindow(open.form.activeWindowStart, open.form.activeWindowEnd),
            dueDateError = validateDueDate(open.form.dueDate),
            penaltyError = if (open.form.hasTimeWindow) ChoreValidator.validatePenalty(open.form.penalty)?.toUiText() else null,
        )
        val points = form.points.trim().toIntOrNull()
        val penalty = if (form.hasTimeWindow) form.penalty.trim().toIntOrNull() else 0
        if (form.hasErrors || points == null || penalty == null || assigneeId == null) {
            updateRole { it.copy(addChore = open.copy(form = form, submitError = null)) }
            return
        }

        val now = timeProvider.now()
        val chore = Chore(
            id = randomUUID(),
            familyId = currentState.shared.user.familyId,
            name = form.name.trim(),
            description = null,
            points = points,
            status = ChoreStatus.PENDING,
            assignedTo = assigneeId,
            createdBy = currentState.shared.user.id,
            createdAt = now,
            updatedAt = now,
            recurrence = form.recurrence,
            activeDays = form.activeDays.sorted(),
            activeWindowStart = form.activeWindowStart.toMinutesOfDay(),
            activeWindowEnd = form.activeWindowEnd.toMinutesOfDay(),
            penalty = penalty,
            requiresPhotoProof = form.requiresPhotoProof,
            // A custom picture is attached after the create (saveChoreImageFromPath), never sent as a temp path.
            iconName = form.iconName,
            parentChoreId = null,
            dueDate = form.dueDate.takeIf { it.isNotBlank() }?.let { parseDateToEpochMillis(it) }
        )
        // Set before the launch, so a double tap creates one chore.
        updateRole { it.copy(addChore = AddChoreState.Open(form = form, isSaving = true)) }

        viewModelScope.launch {
            choreRepository.createChore(chore)
                .onSuccess {
                    updateRole { it.copy(addChore = AddChoreState.Closed) }
                    form.tempImagePath?.let { saveChoreImageFromPath(chore.familyId, chore.id, it) }
                }
                .onFailure { error ->
                    logger.e { "Failed to create chore: $error" }
                    updateRole {
                        it.copy(
                            addChore = AddChoreState.Open(
                                form = form,
                                submitError = UiText.StringResource(Res.string.chore_create_failed)
                            )
                        )
                    }
                }
        }
    }

    private fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String) {
        viewModelScope.launch {
            updateRole { it.copy(isSavingChoreImage = true) }
            choreRepository.saveChoreImageFromPath(familyId, choreId, filePath)
                .onSuccess {
                    updateRole { it.copy(isSavingChoreImage = false) }
                    loadDashboardData(isRefreshing = true)
                }
                .onFailure { e ->
                    logger.e { "Failed to upload image from path for chore $choreId: $e" }
                    updateRole { it.copy(isSavingChoreImage = false) }
                }
        }
    }

    private fun approveChore(choreId: String) {
        val currentState = _state.value as? DashboardState.Success ?: return
        viewModelScope.launch {
            choreRepository.updateChoreStatus(
                familyId = currentState.shared.user.familyId,
                choreId = choreId,
                newStatus = ChoreStatus.APPROVED,
                adminId = currentState.shared.user.id
            ).onSuccess {
                // Before the sync, which also waits for picture downloads.
                currentState.shared.chores.find { it.id == choreId }
                    ?.let { showChorePoints(it, ChoreStatus.APPROVED, currentState.shared.user.id) }
                syncAfterChange(currentState.shared.user.familyId)
            }.onFailure { error ->
                reportChoreUpdateFailure("approve", error)
            }
        }
    }

    /** Before the window ends the child can try again; after it the decline is final and takes the penalty. */
    private fun declineChore(choreId: String) = decideChore(choreId, "decline") { chore ->
        if (chore.isWindowOver(timeProvider.now())) ChoreStatus.REJECTED else ChoreStatus.PENDING
    }

    private fun decideMissedChore(choreId: String, action: String, newStatus: ChoreStatus) = decideChore(choreId, action) { chore ->
        newStatus.takeIf { chore.isMissed(timeProvider.now()) } // null: submitted in the meantime
    }

    private fun decideChore(choreId: String, action: String, decide: (Chore) -> ChoreStatus?) {
        val shared = currentSuccess()?.shared ?: return
        val chore = shared.chores.find { it.id == choreId } ?: return
        val newStatus = decide(chore) ?: return
        viewModelScope.launch {
            choreRepository.updateChoreStatus(
                familyId = shared.user.familyId,
                choreId = choreId,
                newStatus = newStatus,
                adminId = shared.user.id
            ).onSuccess {
                showChorePoints(chore, newStatus, shared.user.id)
                syncAfterChange(shared.user.familyId)
            }.onFailure { error ->
                reportChoreUpdateFailure(action, error)
            }
        }
    }

    /** Local copy of the decision's ledger entry, held until the server (which records its own) confirms [newStatus]. */
    private suspend fun showChorePoints(chore: Chore, newStatus: ChoreStatus, parentId: String) {
        val points = chorePointsTransaction(chore, newStatus, parentId, timeProvider.now()) ?: return
        transactionRepository.addTransaction(points, ChoreStatusConfirmation(chore.id, newStatus))
    }

    private companion object {
        /** `delay` stands still while a phone sleeps, so look at the clock at least once a minute. */
        const val MAX_MISSED_WAIT_MS = 60_000L
        const val INVITE_CHECK_MS = 3_000L
    }
}
