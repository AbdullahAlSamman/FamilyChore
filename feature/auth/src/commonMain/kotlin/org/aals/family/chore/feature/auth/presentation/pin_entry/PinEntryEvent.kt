package org.aals.family.chore.feature.auth.presentation.pin_entry

import org.aals.family.chore.core.domain.model.UserRole

sealed interface PinEntryEvent {
    data class PinVerified(val role: UserRole) : PinEntryEvent
    data object NavigateBack : PinEntryEvent
}
