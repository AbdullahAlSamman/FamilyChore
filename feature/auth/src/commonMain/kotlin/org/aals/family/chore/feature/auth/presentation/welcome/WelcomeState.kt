package org.aals.family.chore.feature.auth.presentation.welcome

import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.presentation.UiText

sealed interface WelcomeState {
    /**
     * Connectivity, language and actions stay visible while families load or fail,
     * so only the families list has phases ([FamiliesState]).
     */
    data class Content(
        val serverName: String? = null,
        val families: FamiliesState = FamiliesState.Loading,
        val currentLanguage: AppLanguage = AppLanguage.ENGLISH,
        val isOfflineMode: Boolean = false,
        val isServerReachable: Boolean = true
    ) : WelcomeState
}

sealed interface FamiliesState {
    data object Loading : FamiliesState
    data class Loaded(val families: List<Family>) : FamiliesState
    data class Error(val message: UiText) : FamiliesState
}
