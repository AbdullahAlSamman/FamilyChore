package org.aals.family.chore.feature.auth.presentation.create_family

sealed interface CreateFamilyAction {
    data class OnFamilyNameChange(val name: String) : CreateFamilyAction
    data class OnParentNicknameChange(val nickname: String) : CreateFamilyAction
    data class OnPinChange(val pin: String) : CreateFamilyAction
    data class OnPinConfirmationChange(val pin: String) : CreateFamilyAction
    data object OnCreateClick : CreateFamilyAction
    data object OnBackClick : CreateFamilyAction
}
