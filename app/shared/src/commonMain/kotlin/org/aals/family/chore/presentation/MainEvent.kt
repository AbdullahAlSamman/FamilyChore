package org.aals.family.chore.presentation

sealed interface MainEvent {
    data class NavigateToUserSelection(val familyId: String) : MainEvent
    data object NavigateToAuth : MainEvent
}
