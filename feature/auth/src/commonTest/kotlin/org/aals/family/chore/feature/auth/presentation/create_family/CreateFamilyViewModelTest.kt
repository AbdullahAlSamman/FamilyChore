package org.aals.family.chore.feature.auth.presentation.create_family

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.feature.auth.presentation.FakeAuthRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateFamilyViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var viewModel: CreateFamilyViewModel
    private lateinit var authRepository: FakeAuthRepository

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        viewModel = CreateFamilyViewModel(authRepository, Logger.withTag("Test"))
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun fillValidForm(pin: String = "1234", confirmation: String = pin) {
        viewModel.onAction(CreateFamilyAction.OnFamilyNameChange("The Smith"))
        viewModel.onAction(CreateFamilyAction.OnParentNicknameChange("Dad"))
        viewModel.onAction(CreateFamilyAction.OnPinChange(pin))
        viewModel.onAction(CreateFamilyAction.OnPinConfirmationChange(confirmation))
    }

    private fun content() = viewModel.state.value as CreateFamilyState.Content

    @Test
    fun `creating family with valid data and PIN signs the founder in`() = runTest {
        fillValidForm()

        viewModel.events.test {
            viewModel.onAction(CreateFamilyAction.OnCreateClick)
            assertThat(awaitItem()).isEqualTo(CreateFamilyEvent.FamilyCreated)
        }
        assertThat(authRepository.createdWithPin).isEqualTo("1234")
    }

    @Test
    fun `creating family with empty fields sets field errors`() = runTest {
        viewModel.onAction(CreateFamilyAction.OnCreateClick)
        
        viewModel.state.test {
            val state = awaitItem() as CreateFamilyState.Content
            assertThat(state.familyNameError != null).isEqualTo(true)
            assertThat(state.nicknameError != null).isEqualTo(true)
            assertThat(state.pinError != null).isEqualTo(true)
        }
        assertThat(authRepository.createdWithPin).isNull()
    }

    @Test
    fun `a PIN that is too short or not digits is refused`() = runTest {
        fillValidForm(pin = "12")
        viewModel.onAction(CreateFamilyAction.OnCreateClick)
        assertThat(content().pinError != null).isTrue()

        fillValidForm(pin = "12ab")
        viewModel.onAction(CreateFamilyAction.OnCreateClick)
        assertThat(content().pinError != null).isTrue()

        assertThat(authRepository.createdWithPin).isNull()
    }

    @Test
    fun `a repeated PIN that differs is refused`() = runTest {
        fillValidForm(pin = "1234", confirmation = "1243")

        viewModel.onAction(CreateFamilyAction.OnCreateClick)

        assertThat(content().pinError).isNull()
        assertThat(content().pinConfirmationError != null).isTrue()
        assertThat(authRepository.createdWithPin).isNull()
    }

    @Test
    fun `typing clears PIN errors and input over 8 digits is ignored`() = runTest {
        fillValidForm(pin = "1234", confirmation = "1243")
        viewModel.onAction(CreateFamilyAction.OnCreateClick)

        viewModel.onAction(CreateFamilyAction.OnPinConfirmationChange("1234"))
        viewModel.onAction(CreateFamilyAction.OnPinChange("123456789"))

        assertThat(content().pinConfirmationError).isNull()
        assertThat(content().pin).isEqualTo("1234")
    }
}
