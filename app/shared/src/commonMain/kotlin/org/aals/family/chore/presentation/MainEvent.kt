package org.aals.family.chore.presentation

sealed interface MainEvent {
    data class NavigateToUserSelection(val familyId: String, val signInAgain: Boolean = false) : MainEvent
    data object NavigateToAuth : MainEvent
    data class NavigateToWelcome(val pairingLost: Boolean) : MainEvent
}
