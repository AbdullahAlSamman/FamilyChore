package org.aals.family.chore.feature.auth.presentation.pin_entry

import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.map
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.auth.presentation.PinlessSignIn
import org.aals.family.chore.feature.auth.presentation.signInWithoutPin

class PinEntryViewModel(
    private val authRepository: AuthRepository,
    private val savedStateHandle: SavedStateHandle,
    private val logger: Logger
) : ViewModel() {

    private val userId: String = checkNotNull(savedStateHandle["userId"])

    private val _state = MutableStateFlow<PinEntryState>(PinEntryState.Checking())
    val state = _state.asStateFlow()

    private val _events = Channel<PinEntryEvent>()
    val events = _events.receiveAsFlow()

    // Declared before init: initializers run in source order, so a later `= null` would wipe the role init loaded.
    private var userRole: UserRole? = null
    private var signInJob: Job? = null
    private var isSignedIn = false

    init {
        loadUserAndCheckRequirement()
    }

    /** The role loaded at init, or fetched again if that load failed. */
    private suspend fun resolveRole(): Result<UserRole, DataError.Network> {
        userRole?.let { return Result.Success(it) }
        return authRepository.getUser(userId).map { it.role }
    }

    /** Runs [block]; whoever leaves the screen after signing in but before the dashboard opens is signed out again. */
    private fun launchSignIn(block: suspend () -> Unit) {
        signInJob = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                // Before that the repository cleans up; a late sign-out here could hit the next member.
                if (isSignedIn) withContext(NonCancellable) { authRepository.signOut() }
                throw e
            }
        }
    }

    private fun loadUserAndCheckRequirement() {
        launchSignIn {
            authRepository.getUser(userId)
                .onSuccess { user ->
                    userRole = user.role
                    val isParent = user.role == UserRole.PARENT
                    if (!isParent && !user.requiresPin) {
                        logger.d { "PIN not required for child, bypassing" }
                        when (val signIn = authRepository.signInWithoutPin(user.id)) {
                            PinlessSignIn.SignedIn -> {
                                isSignedIn = true
                                _events.send(PinEntryEvent.PinVerified(user.role))
                            }
                            PinlessSignIn.PinRequired -> _state.value = PinEntryState.Entering()
                            is PinlessSignIn.Failed -> _state.value = PinEntryState.Entering(error = signIn.error.toUiText())
                        }
                    } else {
                        _state.value = PinEntryState.Entering()
                    }
                }
                .onFailure { e ->
                    logger.e { "Failed to fetch user profile: $e" }
                    _state.value = PinEntryState.Entering(error = e.toUiText())
                }
        }
    }

    fun onAction(action: PinEntryAction) {
        val currentState = _state.value
        
        if (action == PinEntryAction.OnBackClick) {
            // The ViewModel outlives the back animation, long enough to finish a sign-in.
            signInJob?.cancel()
            viewModelScope.launch {
                _events.send(PinEntryEvent.NavigateBack)
            }
            return
        }

        if (currentState !is PinEntryState.Entering) return

        when (action) {
            is PinEntryAction.OnPinChange -> {
                if (action.pin.length <= 8) {
                    _state.value = currentState.copy(pin = action.pin, error = null)
                }
            }
            PinEntryAction.OnSubmit -> {
                val pinError = AuthValidator.validatePin(currentState.pin)
                if (pinError == null) {
                    submitPin()
                } else {
                    _state.value = currentState.copy(error = pinError.toUiText())
                }
            }
            PinEntryAction.OnBackClick -> Unit
        }
    }

    private fun submitPin() {
        val currentState = _state.value as? PinEntryState.Entering ?: return
        val pin = currentState.pin

        launchSignIn {
            logger.d { "Submitting PIN" }
            _state.value = PinEntryState.Verifying(pin)

            authRepository.verifyPin(userId, pin)
                .onSuccess {
                    isSignedIn = true
                    logger.d { "PIN operation successful" }
                    resolveRole()
                        .onSuccess { role -> _events.send(PinEntryEvent.PinVerified(role)) }
                        .onFailure { error ->
                            logger.e { "Failed to resolve role for user $userId: $error" }
                            _state.value = PinEntryState.Entering(pin = pin, error = error.toUiText())
                        }
                }
                .onFailure { error ->
                    logger.e { "PIN operation failed for user $userId: $error" }
                    _state.value = PinEntryState.Entering(pin = pin, error = error.toUiText())
                }
        }
    }
}
