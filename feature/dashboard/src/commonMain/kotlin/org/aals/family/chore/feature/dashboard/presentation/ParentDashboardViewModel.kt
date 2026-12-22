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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.PairingToken
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.getOrElse
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.util.isDateInPast
import org.aals.family.chore.core.domain.util.isWithinActiveWindow
import org.aals.family.chore.core.domain.util.localMinutesOfDay
import org.aals.family.chore.core.domain.util.parseDateToEpochMillis
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.usecase.chorePointsTransaction
import org.aals.family.chore.core.domain.util.toMinutesOfDay
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.dashboard.domain.model.BehaviorDefaults
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentOverviewRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTabRoute
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase

/**
 * Parent dashboard: overview, task management, behavior points, approvals, family management
 * (members, PINs, invites), profile pictures and chore images.
 */
class ParentDashboardViewModel(
    authRepository: AuthRepository,
    transactionRepository: TransactionRepository,
    choreRepository: ChoreRepository,
    observeConnectivityUseCase: ObserveConnectivityUseCase,
    connectivityRepository: ConnectivityRepository,
    choreGenerationUseCase: ChoreGenerationUseCase,
    appPreferences: AppPreferencesRepository,
    private val profilePictureRepository: ProfilePictureRepository,
    hardwareAvailabilityRepository: HardwareAvailabilityRepository,
    filterChoresForUser: FilterChoresForUserUseCase,
    pendingCounts: PendingCountsUseCase,
    logger: Logger,
    timeProvider: TimeProvider,
) : BaseDashboardViewModel<ParentRoleState>(
    expectedRole = UserRole.PARENT,
    authRepository = authRepository,
    transactionRepository = transactionRepository,
    choreRepository = choreRepository,
    observeConnectivityUseCase = observeConnectivityUseCase,
    connectivityRepository = connectivityRepository,
    choreGenerationUseCase = choreGenerationUseCase,
    appPreferences = appPreferences,
    hardwareAvailabilityRepository = hardwareAvailabilityRepository,
    filterChoresForUser = filterChoresForUser,
    pendingCounts = pendingCounts,
    logger = logger,
    timeProvider = timeProvider,
) {


    init {
        startDashboard()
    }

    override fun initialRole(user: User, familyMembers: List<User>, previous: ParentRoleState?): ParentRoleState =
        ParentRoleState(
            selectedAssigneeId = selectAssignee(previous?.selectedAssigneeId, familyMembers),
            behaviorItems = BehaviorDefaults.defaultItems,
            addChore = previous?.addChore ?: AddChoreState.Closed,
            addMemberForm = previous?.addMemberForm ?: AddMemberFormState(),
            inviteQrContent = previous?.inviteQrContent,
            pinSetupTarget = previous?.pinSetupTarget,
            pinSetupError = previous?.pinSetupError,
            pinSetupSaving = previous?.pinSetupSaving ?: false,
            memberPictures = previous?.memberPictures ?: emptyMap(),
        )

    /** The child new chores and behavior points go to, never a parent; null while the family has no child. */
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

    override fun handleParentAction(action: ParentDashboardAction) {
        when (action) {
            is DashboardAction.SelectAssignee -> {
                updateRole { it.copy(selectedAssigneeId = action.userId) }
                updateAddChoreForm { it.copy(assigneeError = null) }
            }
            is DashboardAction.AwardPoints -> awardPoints(action.targetUserId, action.item)
            DashboardAction.OpenAddChore -> updateRole {
                if (it.addChore is AddChoreState.Closed) it.copy(addChore = AddChoreState.Open()) else it
            }
            DashboardAction.DismissAddChore -> dismissAddChore()
            DashboardAction.CreateChore -> createChore()
            is DashboardAction.ApproveChore -> approveChore(action.choreId)
            is DashboardAction.DeclineChore -> declineChore(action.choreId)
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
                    val target = (_state.value as? DashboardState.Success)
                        ?.shared?.familyMembers?.find { it.id == action.userId }
                    if (target != null) {
                        updateRole { 
                            it.copy(
                                pinSetupTarget = target, 
                                pinSetupDraft = "",
                                isPinSetupVisible = false,
                                pinSetupError = null, 
                                isPinChangeMode = false
                            ) 
                        }
                    }
                } else {
                    updateUserPinRequirement(action.userId, false)
                }
            }
            is DashboardAction.ChangeMemberPin -> openChangePinDialog(action.userId)
            is DashboardAction.OnPinSetupDraftChange -> {
                updateRole { it.copy(pinSetupDraft = action.pin, pinSetupError = null) }
            }
            DashboardAction.TogglePinSetupVisibility -> {
                updateRole { it.copy(isPinSetupVisible = !it.isPinSetupVisible) }
            }
            is DashboardAction.ConfirmChildPinSetup -> confirmChildPinSetup(
                userId = action.userId,
                pin = action.pin,
                enableRequiresPin = action.enableRequiresPin
            )
            DashboardAction.DismissChildPinSetup -> updateRole {
                it.copy(
                    pinSetupTarget = null, 
                    pinSetupDraft = "",
                    isPinSetupVisible = false,
                    pinSetupError = null, 
                    isPinChangeMode = false
                )
            }
            is DashboardAction.ShowInviteQr -> showInviteQr(
                userId = action.userId,
                role = (_state.value as? DashboardState.Success)?.shared?.familyMembers
                    ?.find { it.id == action.userId }?.role
            )
            DashboardAction.DismissInviteQr -> updateRole { it.copy(inviteQrContent = null) }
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
                    if (!currentState.shared.isOfflineMode) {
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

    private fun openChangePinDialog(userId: String) {
        val target = (_state.value as? DashboardState.Success)
            ?.shared?.familyMembers?.find { it.id == userId }
        if (target != null) {
            updateRole { 
                it.copy(
                    pinSetupTarget = target, 
                    pinSetupDraft = "",
                    isPinSetupVisible = false,
                    pinSetupError = null, 
                    isPinChangeMode = true
                ) 
            }
        }
    }

    private fun confirmChildPinSetup(userId: String, pin: String, enableRequiresPin: Boolean) {
        val validationError = AuthValidator.validatePin(pin)
        if (validationError != null) {
            updateRole { it.copy(pinSetupError = validationError.toUiText()) }
            return
        }

        viewModelScope.launch {
            updateRole { it.copy(pinSetupError = null, pinSetupSaving = true) }
            authRepository.setupPin(userId, pin)
                .onSuccess {
                    val currentState = _state.value as? DashboardState.Success
                    val isOwnPin = currentState?.shared?.user?.id == userId

                    if (enableRequiresPin) {
                        authRepository.updateUserPinRequirement(userId, true)
                            .onSuccess {
                                updateRole {
                                    it.copy(
                                        pinSetupTarget = null,
                                        pinSetupDraft = "",
                                        isPinSetupVisible = false,
                                        pinSetupError = null,
                                        pinSetupSaving = false,
                                        isPinChangeMode = false
                                    )
                                }
                                _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.child_pin_set_success)))
                                loadDashboardData(isRefreshing = true)
                            }
                            .onFailure { e ->
                                logger.e { "Failed to enable PIN requirement for $userId: $e" }
                                updateRole { it.copy(pinSetupError = e.toUiText(), pinSetupSaving = false) }
                            }
                    } else {
                        // Direct PIN override (admin reset / change). Does not touch requiresPin.
                        updateRole {
                            it.copy(
                                pinSetupTarget = null,
                                pinSetupDraft = "",
                                isPinSetupVisible = false,
                                pinSetupError = null,
                                pinSetupSaving = false,
                                isPinChangeMode = false
                            )
                        }
                        loadDashboardData(isRefreshing = true)
                        if (isOwnPin) {
                            // Security: force re-auth with the new PIN via User Selection
                            _events.send(
                                DashboardEvent.Logout(
                                    isServerOnline = currentState.shared.isServerReachable,
                                    familyId = currentState.shared.user.familyId
                                )
                            )
                        } else {
                            _events.send(DashboardEvent.ShowMessage(UiText.StringResource(Res.string.member_pin_change_success)))
                        }
                    }
                }
                .onFailure { e ->
                    logger.e { "Failed to set PIN for $userId: $e" }
                    updateRole { it.copy(pinSetupError = e.toUiText(), pinSetupSaving = false) }
                }
        }
    }

    private fun showInviteQr(userId: String?, role: UserRole?) {
        val currentState = _state.value as? DashboardState.Success ?: return
        // Single-device mode has no server to pair with. Reachability is enforced by the onAction gate.
        if (currentState.shared.isOfflineMode) return

        viewModelScope.launch {
            authRepository.generatePairingToken(currentState.shared.user.familyId)
                .onSuccess { token ->
                    val serverUrl = appPreferences.getServerUrl() ?: ""
                    val pairingToken = PairingToken(
                        token = token,
                        serverIp = serverUrl,
                        familyId = currentState.shared.user.familyId,
                        userId = userId,
                        familyName = "", // Set in pairing token generation on server or handled by UI
                        role = role
                    )
                    val json = Json.encodeToString(pairingToken)
                    updateRole { it.copy(inviteQrContent = json) }
                }
                .onFailure { e ->
                    logger.e { "Failed to generate pairing token: $e" }
                }
        }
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
                triggerSyncFallback(currentState.shared.user.familyId)
            }.onFailure { error ->
                reportChoreUpdateFailure("approve", error)
            }
        }
    }

    private fun declineChore(choreId: String) {
        val currentState = _state.value as? DashboardState.Success ?: return
        viewModelScope.launch {
            val chore = currentState.shared.chores.find { it.id == choreId } ?: return@launch
            
            // Declined inside the active window: back to PENDING so the child can retry.
            // Declined after the window ended (or the due day passed): REJECTED with penalty.
            val now = timeProvider.now()
            val windowStart = chore.activeWindowStart
            val windowEnd = chore.activeWindowEnd
            val isWindowPassed = (windowStart != null || windowEnd != null) &&
                !isWithinActiveWindow(localMinutesOfDay(now), windowStart, windowEnd)

            val newStatus = if (isWindowPassed) ChoreStatus.REJECTED else ChoreStatus.PENDING
            
            choreRepository.updateChoreStatus(
                familyId = currentState.shared.user.familyId,
                choreId = choreId,
                newStatus = newStatus,
                adminId = currentState.shared.user.id
            ).onSuccess {
                showChorePoints(chore, newStatus, currentState.shared.user.id)
                triggerSyncFallback(currentState.shared.user.familyId)
            }.onFailure { error ->
                reportChoreUpdateFailure("decline", error)
            }
        }
    }

    /** Local copy of the decision's ledger entry, held until the server (which records its own) confirms [newStatus]. */
    private suspend fun showChorePoints(chore: Chore, newStatus: ChoreStatus, parentId: String) {
        val points = chorePointsTransaction(chore, newStatus, parentId, timeProvider.now()) ?: return
        transactionRepository.addTransaction(points, ChoreStatusConfirmation(chore.id, newStatus))
    }

    private fun awardPoints(targetUserId: String, item: BehaviorItem) {
        val currentState = _state.value as? DashboardState.Success ?: return
        viewModelScope.launch {
            val now = timeProvider.now()
            val transaction = Transaction(
                id = randomUUID(),
                familyId = currentState.shared.user.familyId,
                userId = targetUserId,
                adminId = currentState.shared.user.id,
                amount = item.points,
                type = if (item.points >= 0) TransactionType.BONUS else TransactionType.PENALTY,
                timestamp = now,
                note = item.name
            )

            transactionRepository.addTransaction(transaction)
                .onFailure { error ->
                    logger.e { "Failed to award points: $error" }
                }
        }
    }
}
