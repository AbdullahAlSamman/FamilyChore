package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.presentation.UiText

sealed interface DashboardEvent {
    data class Logout(val isServerOnline: Boolean, val familyId: String?) : DashboardEvent
    /** The server is back but did not accept the sign-in from saved data. */
    data class SignInAgain(val familyId: String?) : DashboardEvent
    data object NavigateToSettings : DashboardEvent
    data class ShowMessage(val message: UiText) : DashboardEvent

    /** The signed-in user's real role differs from the dashboard the route selected; navigate to the matching one. */
    data class RoleMismatch(val actualRole: UserRole) : DashboardEvent
}
