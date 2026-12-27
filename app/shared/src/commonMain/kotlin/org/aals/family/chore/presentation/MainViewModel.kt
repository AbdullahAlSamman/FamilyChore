package org.aals.family.chore.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.locale.AppLocaleApplier
import org.aals.family.chore.core.domain.sync.BackgroundSyncScheduler
import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.SessionRepository
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.feature.auth.presentation.navigation.ModeSelectionRoute
import org.aals.family.chore.feature.auth.presentation.navigation.ServerDiscoveryRoute
import org.aals.family.chore.feature.auth.presentation.navigation.UserSelectionRoute
import org.aals.family.chore.feature.auth.presentation.navigation.WelcomeRoute

class MainViewModel(
    private val appPreferences: AppPreferencesRepository,
    private val sessionRepository: SessionRepository,
    private val authRepository: AuthRepository,
    private val localeApplier: AppLocaleApplier,
    private val syncScheduler: BackgroundSyncScheduler,
    private val connectivityRepository: ConnectivityRepository
) : ViewModel() {

    private val _state = MutableStateFlow<MainState>(MainState.Loading)
    val state = _state.asStateFlow()

    private val _events = Channel<MainEvent>()
    val events = _events.receiveAsFlow()

    init {
        checkInitialState()
        observeLanguage()
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            appPreferences.setLanguage(language)
        }
    }

    /**
     * Signs out and emits where to navigate: user selection if a family is known, else the auth graph.
     * [signInAgain]: the server is back but wants a new sign-in, which user selection explains.
     */
    fun onLogout(familyId: String?, signInAgain: Boolean = false) {
        viewModelScope.launch {
            authRepository.signOut()
            val targetFamilyId = familyId ?: sessionRepository.getFamilyId()
            if (targetFamilyId != null) {
                _events.send(MainEvent.NavigateToUserSelection(targetFamilyId, signInAgain))
            } else {
                sessionRepository.clear()
                // Device leaves the family: stop syncing the old family's data into Room.
                syncScheduler.cancel()
                _events.send(MainEvent.NavigateToAuth)
            }
        }
    }

    /** The device just created, joined or signed in to its family: start the background sync, never in single-device mode. */
    fun onOnboardingComplete() {
        viewModelScope.launch {
            val familyId = sessionRepository.getFamilyId() ?: return@launch
            if (appPreferences.getOfflineMode() != true) syncScheduler.schedule(familyId)
        }
    }

    /** The server refused the device credential: unpair, stop syncing the old family and go to Welcome. */
    fun onPairingLost() {
        viewModelScope.launch {
            authRepository.leaveFamily()
            syncScheduler.cancel()
            _events.send(MainEvent.NavigateToWelcome(pairingLost = true))
        }
    }

    private fun checkInitialState() {
        viewModelScope.launch {
            val isOffline = appPreferences.getOfflineMode()
            val serverUrl = appPreferences.getServerUrl()
            var familyId = sessionRepository.getFamilyId()
            var token = sessionRepository.getToken()
            var pairingLost = false

            if (isOffline != true && (token != null || familyId != null) && sessionRepository.getDeviceToken() == null) {
                // Paired before device credentials existed: the server refuses the old token, so join again.
                Logger.w { "Pairing without a device credential found; the device has to join its family again" }
                authRepository.leaveFamily()
                syncScheduler.cancel()
                familyId = null
                token = null
                pairingLost = true
            }

            val destination = when {
                token != null || familyId != null -> {
                    // Schedule background sync if configured
                    if (isOffline != true && familyId != null) {
                        syncScheduler.schedule(familyId)
                    }
                    UserSelectionRoute(familyId = familyId)
                }
                isOffline == null -> ModeSelectionRoute
                isOffline -> WelcomeRoute()
                serverUrl != null -> checkServerHealthRoute(pairingLost)
                else -> ServerDiscoveryRoute()
            }

            _state.value = MainState.Success(
                startDestination = destination,
                language = appPreferences.getLanguage().also(localeApplier::apply)
            )
        }
    }

    private suspend fun checkServerHealthRoute(pairingLost: Boolean): Any {
        val result = connectivityRepository.checkHealth()
        return if (result is Result.Success) {
            WelcomeRoute(pairingLost = pairingLost)
        } else {
            ServerDiscoveryRoute(isErrorMode = true)
        }
    }

    private fun observeLanguage() {
        appPreferences.language
            .onEach { newLang ->
                localeApplier.apply(newLang)
                _state.update { currentState ->
                    if (currentState is MainState.Success) {
                        currentState.copy(language = newLang)
                    } else {
                        currentState
                    }
                }
            }
            .launchIn(viewModelScope)
    }
}
