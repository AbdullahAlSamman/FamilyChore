package org.aals.family.chore.feature.dashboard.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository

class SettingsViewModel(
    private val appPreferences: AppPreferencesRepository
) : ViewModel() {

    val state: StateFlow<SettingsState> = appPreferences.language
        .map { language -> SettingsState.Content(language = language) as SettingsState }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SettingsState.Loading
        )

    fun onAction(action: SettingsAction) {
        when (action) {
            is SettingsAction.ChangeLanguage -> {
                viewModelScope.launch {
                    appPreferences.setLanguage(action.language)
                }
            }
        }
    }
}


sealed interface SettingsAction {
    data class ChangeLanguage(val language: AppLanguage) : SettingsAction
}
