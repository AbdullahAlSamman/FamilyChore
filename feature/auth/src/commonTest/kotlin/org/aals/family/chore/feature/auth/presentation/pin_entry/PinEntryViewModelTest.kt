package org.aals.family.chore.feature.auth.presentation.pin_entry

import familychore.core.generated.resources.error_too_many_attempts
import org.aals.family.chore.core.domain.util.DataError
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_pin_invalid_length_error
import familychore.core.generated.resources.error_sign_in_needs_server
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.auth.presentation.FakeAuthRepository
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinEntryViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var viewModel: PinEntryViewModel
    private lateinit var authRepository: FakeAuthRepository
    private val userId = "user123"

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun parentViewModel(): PinEntryViewModel {
        authRepository.users.add(User(userId, "f1", "Parent", UserRole.PARENT, 0, true))
        return PinEntryViewModel(authRepository, SavedStateHandle(mapOf("userId" to userId)), Logger.withTag("Test"))
    }

    @Test
    fun `submitting a 4 digit pin verifies it`() = runTest {
        viewModel = parentViewModel()

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
    }

    @Test
    fun `submitting an 8 digit pin verifies it`() = runTest {
        viewModel = parentViewModel()

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("12345678"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
    }

    @Test
    fun `pin input is capped at 8 digits`() = runTest {
        viewModel = parentViewModel()

        viewModel.state.test {
            assertThat(awaitItem().pin).isEqualTo("")
            viewModel.onAction(PinEntryAction.OnPinChange("12345678"))
            assertThat(awaitItem().pin).isEqualTo("12345678")
            // Typing a 9th digit is rejected; pin stays at 8 digits
            viewModel.onAction(PinEntryAction.OnPinChange("123456789"))
            assertThat(viewModel.state.value.pin).isEqualTo("12345678")
        }
    }

    @Test
    fun `submitting short pin sets error`() = runTest {
        authRepository.users.add(User(userId, "f1", "Parent", UserRole.PARENT, 0, true))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.state.test {
            assertThat(awaitItem().pin).isEqualTo("")
            viewModel.onAction(PinEntryAction.OnPinChange("123"))
            assertThat(awaitItem().pin).isEqualTo("123")
            viewModel.onAction(PinEntryAction.OnSubmit)
            val state = awaitItem() as PinEntryState.Entering
            val error = state.error as? UiText.StringResource
            assertThat(error?.id).isEqualTo(Res.string.auth_pin_invalid_length_error)
        }
    }

    @Test
    fun `parent user with requiresPin false does not bypass`() = runTest {
        authRepository.users.add(User(userId, "f1", "Parent", UserRole.PARENT, 0, false))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            // No event should be emitted automatically
            expectNoEvents()
        }
    }

    @Test
    fun `child user with requiresPin false bypasses automatically`() = runTest {
        authRepository.users.add(User(userId, "f1", "Child", UserRole.CHILD, 0, false))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.CHILD))
        }
        // The bypass still signs the child in, so the server issues a session.
        assertThat(authRepository.selectedUserIds).isEqualTo(listOf(userId))
    }

    @Test
    fun `child the server says has a PIN is asked for it`() = runTest {
        authRepository.users.add(User(userId, "f1", "Child", UserRole.CHILD, 0, false))
        authRepository.selectUserError = DataError.Network.FORBIDDEN
        viewModel = PinEntryViewModel(authRepository, SavedStateHandle(mapOf("userId" to userId)), Logger.withTag("Test"))

        viewModel.events.test { expectNoEvents() }
        assertThat(viewModel.state.value).isEqualTo(PinEntryState.Entering())
    }

    @Test
    fun `locked out PIN sign-in shows the lockout message`() = runTest {
        viewModel = parentViewModel()
        authRepository.verifyPinError = DataError.Network.TOO_MANY_REQUESTS

        viewModel.onAction(PinEntryAction.OnPinChange("1234"))
        viewModel.onAction(PinEntryAction.OnSubmit)

        val error = (viewModel.state.value as PinEntryState.Entering).error as UiText.StringResource
        assertThat(error.id).isEqualTo(Res.string.error_too_many_attempts)
    }

    @Test
    fun `child user with requiresPin true does not bypass`() = runTest {
        authRepository.users.add(User(userId, "f1", "Child", UserRole.CHILD, 0, true))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            expectNoEvents()
        }
    }

    @Test
    fun `verifying pin for existing parent emits parent role`() = runTest {
        authRepository.users.add(User(userId, "f1", "Parent", UserRole.PARENT, 0, true))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
    }

    @Test
    fun `role loaded during init is reused on verify without refetching the user`() = runTest {
        authRepository.users.add(User(userId, "f1", "Parent", UserRole.PARENT, 0, true))
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
        assertThat(authRepository.getUserCalls).isEqualTo(1)
    }

    @Test
    fun `a member this device does not know yet is told to connect to the server`() = runTest {
        viewModel = parentViewModel()
        authRepository.verifyPinError = DataError.Network.SIGN_IN_NEEDS_SERVER

        viewModel.onAction(PinEntryAction.OnPinChange("1234"))
        viewModel.onAction(PinEntryAction.OnSubmit)

        val error = (viewModel.state.value as PinEntryState.Entering).error as UiText.StringResource
        assertThat(error.id).isEqualTo(Res.string.error_sign_in_needs_server)
    }

    @Test
    fun `going back while the PIN is verified signs no one in`() = runTest {
        viewModel = parentViewModel()
        authRepository.verifyPinGate = CompletableDeferred()

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            viewModel.onAction(PinEntryAction.OnBackClick)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.NavigateBack)

            authRepository.verifyPinGate?.complete(Unit)
            expectNoEvents()
        }
        // The repository undoes an unfinished sign-in; a sign-out from here could hit the next member.
        assertThat(authRepository.signOutCalls).isEqualTo(0)
    }

    @Test
    fun `leaving after the PIN was accepted but before the dashboard opens signs out`() = runTest {
        viewModel = parentViewModel()
        // No one collects the events any more: the screen is on its way out.
        viewModel.onAction(PinEntryAction.OnPinChange("1234"))
        viewModel.onAction(PinEntryAction.OnSubmit)
        assertThat(authRepository.signOutCalls).isEqualTo(0)

        viewModel.viewModelScope.cancel()

        assertThat(authRepository.signOutCalls).isEqualTo(1)
    }

    @Test
    fun `leaving for the dashboard keeps the user signed in`() = runTest {
        viewModel = parentViewModel()
        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }

        viewModel.viewModelScope.cancel()

        assertThat(authRepository.signOutCalls).isEqualTo(0)
    }
}
