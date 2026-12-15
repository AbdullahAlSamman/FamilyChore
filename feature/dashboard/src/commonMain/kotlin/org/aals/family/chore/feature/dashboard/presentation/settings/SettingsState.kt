package org.aals.family.chore.feature.dashboard.presentation.settings

import org.aals.family.chore.core.domain.model.AppLanguage

sealed interface SettingsState {
    data object Loading : SettingsState
    data class Content(val language: AppLanguage = AppLanguage.ENGLISH) : SettingsState
}
