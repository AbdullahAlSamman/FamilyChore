package org.aals.family.chore.feature.auth.presentation.mode_selection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository

class ModeSelectionViewModel(
    private val appPreferences: AppPreferencesRepository
) : ViewModel() {

    private val _state = MutableStateFlow<ModeSelectionState>(ModeSelectionState.Content())
    val state = _state.asStateFlow()

    private val _events = Channel<ModeSelectionEvent>()
    val events = _events.receiveAsFlow()

    init {
        observeLanguage()
    }

    fun onAction(action: ModeSelectionAction) {
        when (action) {
            ModeSelectionAction.OnSingleDeviceClick -> {
                viewModelScope.launch {
                    appPreferences.setOfflineMode(true)
                    _events.send(ModeSelectionEvent.NavigateToWelcome)
                }
            }
            ModeSelectionAction.OnMultipleDevicesClick -> {
                viewModelScope.launch {
                    appPreferences.setOfflineMode(false)
                    _events.send(ModeSelectionEvent.NavigateToDiscovery)
                }
            }
            is ModeSelectionAction.OnChangeLanguage -> {
                viewModelScope.launch {
                    appPreferences.setLanguage(action.language)
                }
            }
        }
    }

    private fun observeLanguage() {
        appPreferences.language
            .onEach { currentLang ->
                _state.update { currentState ->
                    when (currentState) {
                        is ModeSelectionState.Content -> currentState.copy(currentLanguage = currentLang)
                        is ModeSelectionState.Loading -> currentState.copy(currentLanguage = currentLang)
                    }
                }
            }
            .launchIn(viewModelScope)
    }
}
