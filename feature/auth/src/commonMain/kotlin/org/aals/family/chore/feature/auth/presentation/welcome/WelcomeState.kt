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
        val isServerReachable: Boolean = true,
        /** Shown above the actions, e.g. why a device that lost its pairing is back here. */
        val notice: UiText? = null,
    ) : WelcomeState {
        /** Joining needs a server; false until the mode is known, so the button never flashes in single-device mode. */
        val canJoinFamily: Boolean get() = families == FamiliesState.NotListed
    }
}

sealed interface FamiliesState {
    /** Multi-device mode: a device joins only by an invite QR code, so no family list. */
    data object NotListed : FamiliesState
    data object Loading : FamiliesState
    data class Loaded(val families: List<Family>) : FamiliesState
    data class Error(val message: UiText) : FamiliesState
}
