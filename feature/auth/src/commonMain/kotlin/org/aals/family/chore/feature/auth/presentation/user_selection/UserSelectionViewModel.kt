package org.aals.family.chore.feature.auth.presentation.user_selection

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_invite_invalid
import familychore.core.generated.resources.auth_sign_in_again
import familychore.core.generated.resources.error_missing_params
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ConnectivityStatus
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.feature.auth.presentation.PinlessSignIn
import org.aals.family.chore.feature.auth.presentation.signInWithoutPin
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText

class UserSelectionViewModel(
    private val authRepository: AuthRepository,
    private val choreRepository: ChoreRepository,
    private val observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val savedStateHandle: SavedStateHandle,
    private val profilePictureRepository: ProfilePictureRepository,
    private val filterChoresForUser: FilterChoresForUserUseCase,
    private val choreGenerationUseCase: ChoreGenerationUseCase,
    private val timeProvider: TimeProvider,
    private val logger: Logger,
) : ViewModel() {

    private val pairingToken: String? = savedStateHandle["pairingToken"]
    private val familyId: String? = savedStateHandle["familyId"]
    private val isFirstTimeOnboarding: Boolean = savedStateHandle["isFirstTimeOnboarding"] ?: false
    private val invitedUserId: String? = savedStateHandle["invitedUserId"]
    private var invitedUserConfirmed = false

    /** Shown until a profile is picked, also over reloads of the list. */
    private var signInAgainNotice: UiText? =
        if (savedStateHandle["signInAgain"] ?: false) UiText.StringResource(Res.string.auth_sign_in_again) else null

    private val _state = MutableStateFlow<UserSelectionState>(UserSelectionState.Loading())
    val state = _state.asStateFlow()

    private val _events = Channel<UserSelectionEvent>()
    val events = _events.receiveAsFlow()

    private var currentConnectivityStatus = ConnectivityStatus()
    private var loadJob: Job? = null
    private var pendingCountsJob: Job? = null

    // Picking a profile means no one is signed in: end any session left from before (also on the server).
    private val signOutJob = viewModelScope.launch {
        if (pairingToken == null) authRepository.signOut()
    }

    init {
        observeConnectivity()
        loadUsers()
    }

    private fun observeConnectivity() {
        var wasReachable = true
        observeConnectivityUseCase()
            .onEach { status ->
                val reconnected = !wasReachable && status.isServerReachable && !status.isOfflineMode
                wasReachable = status.isServerReachable
                currentConnectivityStatus = status
                _state.update { currentState ->
                    when (currentState) {
                        is UserSelectionState.Loading -> currentState.copy(
                            isOfflineMode = status.isOfflineMode,
                            isServerReachable = status.isServerReachable,
                        )
                        is UserSelectionState.Success -> currentState.copy(
                            isOfflineMode = status.isOfflineMode,
                            isServerReachable = status.isServerReachable,
                        )
                        is UserSelectionState.Error -> currentState.copy(
                            isOfflineMode = status.isOfflineMode,
                            isServerReachable = status.isServerReachable,
                        )
                    }
                }
                if (reconnected && familyId != null && pairingToken == null) {
                    logger.i { "Server reachable again; reloading the members of family $familyId" }
                    loadUsers(keepShownList = true)
                }
            }
            .launchIn(viewModelScope)
    }

    /**
     * While the paired server is down the list comes from saved Room data, whose `requiresPin` may be
     * stale (a PIN added since the last sync). Fail closed: only skip the PIN screen when the list is
     * current, i.e. single-device offline mode or a reachable server.
     */
    private fun canTrustListedPinSetting(): Boolean =
        currentConnectivityStatus.isOfflineMode || currentConnectivityStatus.isServerReachable

    fun onAction(action: UserSelectionAction) {
        when (action) {
            is UserSelectionAction.OnUserClick -> {
                logger.d { "User selected: ${action.user.nickname} (${action.user.id})" }
                dismissSignInAgainNotice()
                if (pairingToken != null) {
                    confirmPairing(action.user.id)
                } else {
                    if (action.user.role == UserRole.CHILD && !action.user.requiresPin && canTrustListedPinSetting()) {
                        logger.d { "PIN not required for child, bypassing" }
                        viewModelScope.launch { startPinlessSession(action.user) }
                    } else {
                        viewModelScope.launch {
                            _events.send(UserSelectionEvent.PairingConfirmed(action.user.id))
                        }
                    }
                }
            }
            UserSelectionAction.OnRetryClick -> {
                loadUsers()
            }
        }
    }

    private fun dismissSignInAgainNotice() {
        if (signInAgainNotice == null) return
        signInAgainNotice = null
        _state.update { if (it is UserSelectionState.Success) it.copy(error = null) else it }
    }

    /** With [keepShownList] a list on screen stays there while loading and if loading fails. */
    private fun loadUsers(keepShownList: Boolean = false) {
        logger.d { "Loading users for selection (token: ${pairingToken != null}, familyId: $familyId)" }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (!keepShownList || _state.value !is UserSelectionState.Success) {
                _state.value = UserSelectionState.Loading(
                    isOfflineMode = currentConnectivityStatus.isOfflineMode,
                    isServerReachable = currentConnectivityStatus.isServerReachable,
                )
            }
            // A session that is still ending could answer 401, which reads as a lost pairing below.
            signOutJob.join()
            val result = when {
                pairingToken != null -> authRepository.getPairingUsers(pairingToken)
                familyId != null -> authRepository.getFamilyMembers(familyId)
                else -> {
                    _state.value = UserSelectionState.Error(
                        message = UiText.StringResource(Res.string.error_missing_params),
                        isOfflineMode = currentConnectivityStatus.isOfflineMode,
                        isServerReachable = currentConnectivityStatus.isServerReachable,
                    )
                    return@launch
                }
            }

            result
                .onSuccess { users ->
                    val pictures = mutableMapOf<String, String>()
                    users.forEach { user ->
                        profilePictureRepository.getProfilePicture(user.id)?.let { path ->
                            pictures[user.id] = path
                        }
                    }
                    _state.value = UserSelectionState.Success(
                        users = users,
                        picturePaths = pictures,
                        pendingCounts = (_state.value as? UserSelectionState.Success)?.pendingCounts.orEmpty(),
                        isFromDiscovery = isFirstTimeOnboarding || pairingToken != null,
                        isOfflineMode = currentConnectivityStatus.isOfflineMode,
                        isServerReachable = currentConnectivityStatus.isServerReachable,
                        error = signInAgainNotice,
                    )
                    if (familyId != null) {
                        observePendingCounts(familyId, users)
                    }
                    if (pairingToken != null && !invitedUserConfirmed && users.any { it.id == invitedUserId }) {
                        invitedUserConfirmed = true
                        confirmPairing(invitedUserId!!)
                    }
                }
                .onFailure { error ->
                    if (error == DataError.Network.UNAUTHORIZED && pairingToken == null && !currentConnectivityStatus.isOfflineMode) {
                        // No session is left (signed out above), so the server refused the device credential itself.
                        logger.w { "Device credential refused for family $familyId; pairing lost" }
                        _events.send(UserSelectionEvent.PairingLost)
                        return@onFailure
                    }
                    if (_state.value is UserSelectionState.Success) {
                        logger.w { "Members of family $familyId not reloaded: $error" }
                        return@onFailure
                    }
                    _state.value = UserSelectionState.Error(
                        message = error.toMessage(),
                        isOfflineMode = currentConnectivityStatus.isOfflineMode,
                        isServerReachable = currentConnectivityStatus.isServerReachable,
                    )
                }
        }
    }

    private fun observePendingCounts(familyId: String, users: List<User>) {
        pendingCountsJob?.cancel()
        pendingCountsJob = viewModelScope.launch {
            // Single-device mode only (the use case checks): without it a new day has no instances to count yet.
            choreGenerationUseCase(familyId)
            choreRepository.getChoresForFamily(familyId).collect { chores ->
                val counts = mutableMapOf<String, Int>()
                users.forEach { user ->
                    val count = if (user.role == UserRole.PARENT) {
                        chores.count { it.status == ChoreStatus.PENDING_APPROVAL }
                    } else {
                        // The same chores as on the child's Today tab.
                        filterChoresForUser(chores, user, timeProvider.now())
                            .count { it.assignedTo == user.id && (it.status == ChoreStatus.PENDING || it.status == ChoreStatus.IN_PROGRESS) }
                    }
                    if (count > 0) {
                        counts[user.id] = count
                    }
                }
                _state.update { currentState ->
                    if (currentState is UserSelectionState.Success) {
                        currentState.copy(pendingCounts = counts)
                    } else {
                        currentState
                    }
                }
            }
        }
    }

    private fun confirmPairing(userId: String) {
        val currentToken = pairingToken ?: return
        val currentSuccess = _state.value as? UserSelectionState.Success ?: return

        viewModelScope.launch {
            _state.value = currentSuccess.copy(isConfirming = true, error = null)
            authRepository.confirmPairing(currentToken, userId)
                .onSuccess { user ->
                    _state.value = currentSuccess.copy(isConfirming = false)
                    if (user.role == UserRole.CHILD && !user.requiresPin) {
                        logger.d { "PIN not required for paired child, bypassing" }
                        startPinlessSession(user)
                    } else {
                        _events.send(UserSelectionEvent.PairingConfirmed(user.id))
                    }
                }
                .onFailure { error ->
                    _state.value = currentSuccess.copy(isConfirming = false, error = error.toMessage())
                }
        }
    }

    /** The server answers 400 to an invite that expired, was used or does not fit; no PIN is involved while joining. */
    private fun DataError.toMessage(): UiText =
        if (pairingToken != null && this == DataError.Network.VALIDATION_ERROR) {
            UiText.StringResource(Res.string.auth_invite_invalid)
        } else {
            toUiText()
        }

    /** Signs in a child without a PIN; if the server says a PIN was set since, asks for it instead. */
    private suspend fun startPinlessSession(user: User) {
        when (val signIn = authRepository.signInWithoutPin(user.id)) {
            PinlessSignIn.SignedIn -> _events.send(UserSelectionEvent.PinVerified(user.role))
            PinlessSignIn.PinRequired -> _events.send(UserSelectionEvent.PairingConfirmed(user.id))
            is PinlessSignIn.Failed -> _state.update { current ->
                if (current is UserSelectionState.Success) current.copy(error = signIn.error.toUiText()) else current
            }
        }
    }
}
