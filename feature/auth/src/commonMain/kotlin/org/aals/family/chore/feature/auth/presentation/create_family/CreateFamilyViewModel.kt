package org.aals.family.chore.feature.auth.presentation.create_family

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.validation.AuthValidator
import org.aals.family.chore.core.presentation.toUiText

class CreateFamilyViewModel(
    private val authRepository: AuthRepository,
    private val logger: Logger
) : ViewModel() {

    private val _state = MutableStateFlow(CreateFamilyState.Content())
    val state: StateFlow<CreateFamilyState> = _state.asStateFlow()

    private val _events = Channel<CreateFamilyEvent>()
    val events = _events.receiveAsFlow()

    fun onAction(action: CreateFamilyAction) {
        when (action) {
            is CreateFamilyAction.OnFamilyNameChange -> {
                _state.update { it.copy(familyName = action.name, familyNameError = null) }
            }
            is CreateFamilyAction.OnParentNicknameChange -> {
                _state.update { it.copy(parentNickname = action.nickname, nicknameError = null) }
            }
            is CreateFamilyAction.OnPinChange -> {
                if (action.pin.length <= AuthValidator.PIN_MAX_LENGTH) {
                    _state.update { it.copy(pin = action.pin, pinError = null, pinConfirmationError = null) }
                }
            }
            is CreateFamilyAction.OnPinConfirmationChange -> {
                if (action.pin.length <= AuthValidator.PIN_MAX_LENGTH) {
                    _state.update { it.copy(pinConfirmation = action.pin, pinConfirmationError = null) }
                }
            }
            CreateFamilyAction.OnCreateClick -> createFamily()
            CreateFamilyAction.OnBackClick -> {
                viewModelScope.launch {
                    _events.send(CreateFamilyEvent.NavigateBack)
                }
            }
        }
    }

    private fun createFamily() {
        val familyName = _state.value.familyName.trim()
        val parentNickname = _state.value.parentNickname.trim()

        val pin = _state.value.pin

        val familyNameError = AuthValidator.validateFamilyName(familyName)
        val nicknameError = AuthValidator.validateNickname(parentNickname)
        val pinError = AuthValidator.validatePin(pin)
        val pinConfirmationError = if (pinError == null) {
            AuthValidator.validatePinConfirmation(pin, _state.value.pinConfirmation)
        } else null

        if (familyNameError != null || nicknameError != null || pinError != null || pinConfirmationError != null) {
            _state.update { 
                it.copy(
                    familyNameError = familyNameError?.toUiText(),
                    nicknameError = nicknameError?.toUiText(),
                    pinError = pinError?.toUiText(),
                    pinConfirmationError = pinConfirmationError?.toUiText()
                )
            }
            return
        }

        logger.d { "Creating family: $familyName (Parent: $parentNickname)" }

        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            authRepository.createFamily(familyName, parentNickname, pin)
                .onSuccess {
                    _state.update { it.copy(isLoading = false) }
                    _events.send(CreateFamilyEvent.FamilyCreated)
                }
                .onFailure { error ->
                    _state.update { it.copy(isLoading = false, error = error.toUiText()) }
                }
        }
    }
}
