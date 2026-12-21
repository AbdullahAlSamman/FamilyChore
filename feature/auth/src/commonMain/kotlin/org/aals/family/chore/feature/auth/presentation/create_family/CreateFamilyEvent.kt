package org.aals.family.chore.feature.auth.presentation.create_family

sealed interface CreateFamilyEvent {
    /** The founding parent is created with their PIN and signed in. */
    data object FamilyCreated : CreateFamilyEvent
    data object NavigateBack : CreateFamilyEvent
}
