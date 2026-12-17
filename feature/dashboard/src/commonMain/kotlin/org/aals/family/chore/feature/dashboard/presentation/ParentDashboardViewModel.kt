package org.aals.family.chore.feature.dashboard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.child_pin_set_success
import familychore.core.generated.resources.chore_image_updated_success
import familychore.core.generated.resources.dashboard_load_failed_error
import familychore.core.generated.resources.member_pin_change_success
import familychore.core.generated.resources.picture_updated_success
import familychore.core.generated.resources.time_window_invalid_error
import familychore.core.generated.resources.due_date_past_error
import kotlinx.coroutines.Job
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
import org.aals.family.chore.core.domain.model.PairingToken
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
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
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import org.aals.family.chore.core.domain.util.toMinutesOfDay
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.dashboard.domain.model.BehaviorDefaults
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentOverviewRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTabRoute
import org.aals.family.chore.feature.dashboard.domain.usecase.FilterChoresForUserUseCase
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
    choreGenerationUseCase = choreGenerationUseCase,
    appPreferences = appPreferences,
    hardwareAvailabilityRepository = hardwareAvailabilityRepository,
    filterChoresForUser = filterChoresForUser,
    pendingCounts = pendingCounts,
    logger = logger,
    timeProvider = timeProvider,
) {

    private var proofDownloadJob: Job? = null

    init {
        startDashboard()
    }

    override fun initialRole(user: User, familyMembers: List<User>, previous: ParentRoleState?): ParentRoleState =
        ParentRoleState(
            selectedAssigneeId = previous?.selectedAssigneeId
                ?: familyMembers.firstOrNull { it.role == UserRole.CHILD }?.id
                ?: familyMembers.firstOrNull()?.id,
            behaviorItems = BehaviorDefaults.defaultItems,
            addChoreForm = previous?.addChoreForm ?: AddChoreFormState(),
            addMemberForm = previous?.addMemberForm ?: AddMemberFormState(),
            inviteQrContent = previous?.inviteQrContent,
            pinSetupTarget = previous?.pinSetupTarget,
            pinSetupError = previous?.pinSetupError,
            pinSetupSaving = previous?.pinSetupSaving ?: false,
            memberPictures = previous?.memberPictures ?: emptyMap(),
        )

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
            }
            is DashboardAction.AwardPoints -> awardPoints(action.targetUserId, action.item)
            is DashboardAction.CreateChore -> createChore(action)
            is DashboardAction.ApproveChore -> approveChore(action.choreId, action.targetUserId)
            is DashboardAction.DeclineChore -> declineChore(action.choreId, action.targetUserId)
            is DashboardAction.OnChoreNameChange -> {
                updateRole { it.copy(addChoreForm = it.addChoreForm.copy(nameError = null)) }
            }
            is DashboardAction.OnChorePointsChange -> {
                updateRole { it.copy(addChoreForm = it.addChoreForm.copy(pointsError = null)) }
            }
            is DashboardAction.OnChoreRecurrenceChange -> {
                updateRole { it.copy(addChoreForm = it.addChoreForm.copy(recurrence = action.recurrence)) }
            }
            is DashboardAction.OnChoreDueDateChange -> {
                updateRole {
                    val error = if (action.date.isNotBlank() && isDateInPast(action.date, timeProvider.now())) {
                        UiText.StringResource(Res.string.due_date_past_error)
                    } else null
                    it.copy(addChoreForm = it.addChoreForm.copy(dueDate = action.date, dueDateError = error))
                }
            }
            is DashboardAction.OnChoreActiveDayToggle -> {
                updateRole { 
                    val days = it.addChoreForm.activeDays.toMutableSet()
                    if (days.contains(action.dayNumber)) days.remove(action.dayNumber) else days.add(action.dayNumber)
                    it.copy(addChoreForm = it.addChoreForm.copy(activeDays = days))
                }
            }
            is DashboardAction.OnChoreWindowStartChange -> {
                updateRole {
                    val form = it.addChoreForm.copy(activeWindowStart = action.time)
                    val error = validateTimeWindow(form.activeWindowStart, form.activeWindowEnd)
                    it.copy(addChoreForm = form.copy(timeWindowError = error))
                }
            }
            is DashboardAction.OnChoreWindowEndChange -> {
                updateRole {
                    val form = it.addChoreForm.copy(activeWindowEnd = action.time)
                    val error = validateTimeWindow(form.activeWindowStart, form.activeWindowEnd)
                    it.copy(addChoreForm = form.copy(timeWindowError = error))
                }
            }
            is DashboardAction.OnChorePenaltyChange -> {
                updateRole { it.copy(addChoreForm = it.addChoreForm.copy(penalty = action.penalty)) }
            }
            is DashboardAction.OnChoreRequiresPhotoProofToggle -> {
                updateRole { it.copy(addChoreForm = it.addChoreForm.copy(requiresPhotoProof = action.required)) }
            }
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
            is DashboardAction.ViewPhotoProof -> {
                proofDownloadJob?.cancel()
                val currentState = _state.value as? DashboardState.Success
                if (currentState != null) {
                    updateRole { it.copy(proofViewerChore = action.chore, proofViewerBytes = null) }
                    val proofFileId = action.chore.proofFileId
                    if (!proofFileId.isNullOrBlank()) {
                        proofDownloadJob = viewModelScope.launch {
                            choreRepository.downloadPhotoProof(
                                familyId = currentState.shared.user.familyId,
                                choreId = action.chore.id,
                                proofFileId = proofFileId
                            ).onSuccess { bytes ->
                                updateRole { it.copy(proofViewerBytes = bytes) }
                            }.onFailure {
                                updateRole { it.copy(proofViewerBytes = byteArrayOf()) }
                            }
                        }
                    } else {
                        updateRole { it.copy(proofViewerBytes = byteArrayOf()) }
                    }
                }
            }
            DashboardAction.DismissPhotoProofViewer -> {
                proofDownloadJob?.cancel()
                proofDownloadJob = null
                updateRole { it.copy(proofViewerChore = null, proofViewerBytes = null) }
            }
            DashboardAction.ShowChorePresetPicker -> updateRole {
                it.copy(showChorePresetPicker = true)
            }
            DashboardAction.DismissChorePresetPicker -> updateRole {
                it.copy(showChorePresetPicker = false)
            }
            is DashboardAction.SelectChorePreset -> {
                if (action.choreId == "NEW_CHORE") {
                    val currentTemp = (_state.value as? DashboardState.Success)?.role?.addChoreForm?.tempImagePath
                    if (currentTemp != null) {
                        viewModelScope.launch { choreRepository.clearTempChoreImage(currentTemp) }
                    }
                    val fullPreset = "bundled:" + action.preset.removePrefix("bundled:")
                    updateRole {
                        it.copy(
                            addChoreForm = it.addChoreForm.copy(iconName = fullPreset, tempImagePath = null),
                            choreImageTarget = null,
                            showChorePresetPicker = false
                        )
                    }
                } else {
                    saveChorePreset(action.choreId, action.preset)
                }
            }
            is DashboardAction.OnChoreImagePicked -> {
                if (action.choreId == "NEW_CHORE") {
                    viewModelScope.launch {
                        val currentTemp = (_state.value as? DashboardState.Success)?.role?.addChoreForm?.tempImagePath
                        if (currentTemp != null) {
                            choreRepository.clearTempChoreImage(currentTemp)
                        }
                        choreRepository.saveTempChoreImage(action.imageBytes)
                            .onSuccess { tempPath ->
                                updateRole {
                                    it.copy(
                                        addChoreForm = it.addChoreForm.copy(tempImagePath = tempPath, iconName = null),
                                        choreImageTarget = null
                                    )
                                }
                            }
                            .onFailure {
                                updateRole { it.copy(choreImageTarget = null) }
                            }
                    }
                } else {
                    saveChoreImage(action.choreId, action.imageBytes)
                }
            }
            is DashboardAction.ClearChoreImage -> {
                if (action.choreId == "NEW_CHORE") {
                    val currentTemp = (_state.value as? DashboardState.Success)?.role?.addChoreForm?.tempImagePath
                    if (currentTemp != null) {
                        viewModelScope.launch { choreRepository.clearTempChoreImage(currentTemp) }
                    }
                    updateRole {
                        it.copy(
                            addChoreForm = it.addChoreForm.copy(iconName = null, tempImagePath = null),
                            choreImageTarget = null,
                            showChorePresetPicker = false
                        )
                    }
                } else {
                    saveChorePreset(action.choreId, "")
                }
            }
        }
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
        val exists = choreId == "NEW_CHORE" || ((_state.value as? DashboardState.Success)?.shared?.chores?.any { it.id == choreId } ?: false)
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
        val currentState = _state.value as? DashboardState.Success ?: return
        if (!currentState.shared.isServerReachable && !currentState.shared.isOfflineMode) return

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
        if (currentState.shared.isOfflineMode || !currentState.shared.isServerReachable) return
        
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

    private fun validateTimeWindow(startStr: String, endStr: String): UiText? {
        val startMin = startStr.toMinutesOfDay()
        val endMin = endStr.toMinutesOfDay()
        if (startMin != null && endMin != null && endMin <= startMin) {
            return UiText.StringResource(Res.string.time_window_invalid_error)
        }
        return null
    }

    private fun createChore(action: DashboardAction.CreateChore) {
        val currentState = _state.value as? DashboardState.Success ?: return
        val form = currentState.role.addChoreForm
        val now = timeProvider.now()
        
        val nameError = ChoreValidator.validateName(action.name)
        val pointsError = ChoreValidator.validatePoints(action.points)
        val assigneeError = ChoreValidator.validateAssignee(action.assignedTo)
        val timeWindowError = validateTimeWindow(form.activeWindowStart, form.activeWindowEnd)
        val dueDateError = if (form.dueDate.isNotBlank() && isDateInPast(form.dueDate, now)) {
            UiText.StringResource(Res.string.due_date_past_error)
        } else null
        
        if (nameError != null || pointsError != null || assigneeError != null || timeWindowError != null || dueDateError != null) {
            updateRole {
                it.copy(
                    addChoreForm = it.addChoreForm.copy(
                        nameError = nameError?.toUiText(),
                        pointsError = pointsError?.toUiText(),
                        timeWindowError = timeWindowError,
                        dueDateError = dueDateError
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            val now = timeProvider.now()
            val form = currentState.role.addChoreForm
            val dueDateMillis = form.dueDate.takeIf { it.isNotBlank() }?.let { dateStr ->
                parseDateToEpochMillis(dateStr)
            }
            val selectedIcon = form.iconName ?: form.tempImagePath
            val chore = Chore(
                id = "chore_${action.assignedTo}_$now",
                familyId = currentState.shared.user.familyId,
                name = action.name.trim(),
                description = action.description?.trim(),
                points = action.points,
                status = ChoreStatus.PENDING,
                assignedTo = action.assignedTo,
                createdBy = currentState.shared.user.id,
                createdAt = now,
                updatedAt = now,
                recurrence = action.recurrence,
                activeDays = action.activeDays,
                activeWindowStart = form.activeWindowStart.toMinutesOfDay(),
                activeWindowEnd = form.activeWindowEnd.toMinutesOfDay(),
                penalty = action.penalty,
                requiresPhotoProof = action.requiresPhotoProof,
                iconName = selectedIcon,
                parentChoreId = null,
                dueDate = dueDateMillis
            )
            // Clear form and errors
            updateRole {
                it.copy(
                    addChoreForm = AddChoreFormState()
                )
            }
            
            choreRepository.createChore(chore)
                .onSuccess {
                    if (form.tempImagePath != null) {
                        saveChoreImageFromPath(currentState.shared.user.familyId, chore.id, form.tempImagePath)
                    }
                }
                .onFailure { error ->
                    logger.e { "Failed to create chore: $error" }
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

    private fun approveChore(choreId: String, targetUserId: String) {
        val currentState = _state.value as? DashboardState.Success ?: return
        viewModelScope.launch {
            choreRepository.updateChoreStatus(
                familyId = currentState.shared.user.familyId,
                choreId = choreId,
                newStatus = ChoreStatus.APPROVED,
                adminId = currentState.shared.user.id
            ).onSuccess {
                triggerSyncFallback(currentState.shared.user.familyId)
                val chore = currentState.shared.chores.find { it.id == choreId }
                if (chore != null && chore.points > 0) {
                    val now = timeProvider.now()
                    val transaction = Transaction(
                        id = "tr_${targetUserId}_${choreId}_$now",
                        familyId = currentState.shared.user.familyId,
                        userId = targetUserId,
                        adminId = currentState.shared.user.id,
                        amount = chore.points,
                        type = TransactionType.BONUS,
                        timestamp = now,
                        note = "Chore Approved: ${chore.name}"
                    )
                    transactionRepository.addTransaction(transaction)
                }
            }.onFailure { error ->
                logger.e { "Failed to approve chore: $error" }
            }
        }
    }

    private fun declineChore(choreId: String, targetUserId: String) {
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
                triggerSyncFallback(currentState.shared.user.familyId)
                if (newStatus == ChoreStatus.REJECTED && chore.penalty > 0) {
                    val transaction = Transaction(
                        id = "tr_${targetUserId}_${choreId}_$now",
                        familyId = currentState.shared.user.familyId,
                        userId = targetUserId,
                        adminId = currentState.shared.user.id,
                        amount = -chore.penalty,
                        type = TransactionType.PENALTY,
                        timestamp = now,
                        note = "Chore Missed/Declined: ${chore.name}"
                    )
                    transactionRepository.addTransaction(transaction)
                }
            }.onFailure { error ->
                logger.e { "Failed to decline chore: $error" }
            }
        }
    }

    private fun awardPoints(targetUserId: String, item: BehaviorItem) {
        val currentState = _state.value as? DashboardState.Success ?: return
        viewModelScope.launch {
            val now = timeProvider.now()
            val transaction = Transaction(
                id = "tr_${targetUserId}_${item.id}_$now",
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
