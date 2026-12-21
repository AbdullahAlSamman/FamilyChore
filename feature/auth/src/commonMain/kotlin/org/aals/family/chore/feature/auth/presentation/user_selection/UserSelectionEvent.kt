package org.aals.family.chore.feature.auth.presentation.user_selection

import org.aals.family.chore.core.domain.model.UserRole

sealed interface UserSelectionEvent {
    data class PairingConfirmed(val userId: String) : UserSelectionEvent
    data class PinVerified(val role: UserRole) : UserSelectionEvent
    /** The server no longer accepts this device; it has to join the family again. */
    data object PairingLost : UserSelectionEvent
}
