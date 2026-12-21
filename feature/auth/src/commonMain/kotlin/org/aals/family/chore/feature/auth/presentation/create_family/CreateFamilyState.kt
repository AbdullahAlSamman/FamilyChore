package org.aals.family.chore.feature.auth.presentation.create_family

import org.aals.family.chore.core.presentation.UiText

sealed interface CreateFamilyState {
    /** Form state; submit progress and errors are fields so typed input is never lost. */
    data class Content(
        val familyName: String = "",
        val parentNickname: String = "",
        val pin: String = "",
        val pinConfirmation: String = "",
        val isLoading: Boolean = false,
        val familyNameError: UiText? = null,
        val nicknameError: UiText? = null,
        val pinError: UiText? = null,
        val pinConfirmationError: UiText? = null,
        val error: UiText? = null
    ) : CreateFamilyState
}
