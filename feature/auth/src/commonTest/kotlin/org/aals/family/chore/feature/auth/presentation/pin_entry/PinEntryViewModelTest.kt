package org.aals.family.chore.feature.auth.presentation.pin_entry

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_pin_invalid_length_error
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    @Test
    fun `submitting 4 digit pin in setup mode calls setupPin`() = runTest {
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId, "isSetupMode" to true)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("1234"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
    }

    @Test
    fun `submitting 8 digit pin in setup mode calls setupPin`() = runTest {
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId, "isSetupMode" to true)),
            Logger.withTag("Test")
        )

        viewModel.events.test {
            viewModel.onAction(PinEntryAction.OnPinChange("12345678"))
            viewModel.onAction(PinEntryAction.OnSubmit)
            assertThat(awaitItem()).isEqualTo(PinEntryEvent.PinVerified(UserRole.PARENT))
        }
    }

    @Test
    fun `pin input is capped at 8 digits`() = runTest {
        viewModel = PinEntryViewModel(
            authRepository,
            SavedStateHandle(mapOf("userId" to userId, "isSetupMode" to true)),
            Logger.withTag("Test")
        )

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
}
