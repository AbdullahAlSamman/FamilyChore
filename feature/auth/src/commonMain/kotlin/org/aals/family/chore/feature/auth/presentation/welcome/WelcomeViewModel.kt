package org.aals.family.chore.feature.auth.presentation.welcome

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_pairing_lost
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.SessionRepository
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText

class WelcomeViewModel(
    private val authRepository: AuthRepository,
    private val appPreferences: AppPreferencesRepository,
    private val sessionRepository: SessionRepository,
    private val observeConnectivityUseCase: ObserveConnectivityUseCase,
    private val logger: Logger,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val _state = MutableStateFlow(
        WelcomeState.Content(
            notice = UiText.StringResource(Res.string.auth_pairing_lost)
                .takeIf { savedStateHandle.get<Boolean>("pairingLost") == true }
        )
    )
    val state: StateFlow<WelcomeState> = _state.asStateFlow()

    private val _events = Channel<WelcomeEvent>()
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            // Single-device mode has no server; the name could be left from an earlier choice.
            if (appPreferences.getOfflineMode() == true) return@launch
            val name = appPreferences.getServerName()
            _state.update { it.copy(serverName = name) }
        }
        observeConnectivity()
        observeLanguage()
        loadFamilies()
    }

    private fun observeConnectivity() {
        observeConnectivityUseCase()
            .onEach { status ->
                _state.update {
                    it.copy(
                        isOfflineMode = status.isOfflineMode,
                        isServerReachable = status.isServerReachable,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    fun onAction(action: WelcomeAction) {
        when (action) {
            WelcomeAction.OnSetupNewFamilyClick -> {
                logger.d { "User chose: Setup New Family" }
                viewModelScope.launch {
                    _events.send(WelcomeEvent.NavigateToSetupFamily)
                }
            }
            WelcomeAction.OnJoinFamilyClick -> {
                logger.d { "User chose: Join Existing Family" }
                viewModelScope.launch {
                    _events.send(WelcomeEvent.NavigateToJoinFamily)
                }
            }
            WelcomeAction.OnBackClick -> {
                viewModelScope.launch {
                    appPreferences.setOfflineMode(null)
                    _events.send(WelcomeEvent.NavigateToModeSelection)
                }
            }
            is WelcomeAction.OnFamilyClick -> {
                logger.d { "User clicked family: ${action.family.name}" }
                viewModelScope.launch {
                    // Only single-device families are listed; a paired device needs a device credential (QR).
                    if (appPreferences.getOfflineMode() != true) return@launch
                    sessionRepository.saveFamilyId(action.family.id)
                    _events.send(WelcomeEvent.NavigateToUserSelection(action.family.id))
                }
            }
            is WelcomeAction.OnChangeLanguage -> {
                viewModelScope.launch {
                    appPreferences.setLanguage(action.language)
                }
            }
        }
    }

    private fun observeLanguage() {
        appPreferences.language
            .onEach { currentLang ->
                _state.update { it.copy(currentLanguage = currentLang) }
            }
            .launchIn(viewModelScope)
    }

    private fun loadFamilies() {
        viewModelScope.launch {
            if (appPreferences.getOfflineMode() != true) {
                _state.update { it.copy(families = FamiliesState.NotListed) }
                return@launch
            }
            _state.update { it.copy(families = FamiliesState.Loading) }
            authRepository.getFamilies()
                .onSuccess { families ->
                    _state.update { it.copy(families = FamiliesState.Loaded(families)) }
                }
                .onFailure { error ->
                    _state.update { it.copy(families = FamiliesState.Error(error.toUiText())) }
                }
        }
    }
}
