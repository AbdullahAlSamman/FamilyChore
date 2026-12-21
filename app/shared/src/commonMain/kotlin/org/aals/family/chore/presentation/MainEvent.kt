package org.aals.family.chore.presentation

sealed interface MainEvent {
    data class NavigateToUserSelection(val familyId: String) : MainEvent
    data object NavigateToAuth : MainEvent
    data class NavigateToWelcome(val pairingLost: Boolean) : MainEvent
}
