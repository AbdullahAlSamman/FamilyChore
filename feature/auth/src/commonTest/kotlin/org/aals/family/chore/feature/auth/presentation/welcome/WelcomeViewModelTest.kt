package org.aals.family.chore.feature.auth.presentation.welcome

import familychore.core.generated.resources.auth_pairing_lost
import familychore.core.generated.resources.Res
import org.aals.family.chore.core.presentation.UiText
import androidx.lifecycle.SavedStateHandle
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.data.repository.SessionRepositoryImpl
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.feature.auth.presentation.FakeAuthRepository
import org.aals.family.chore.feature.auth.presentation.FakeConnectivityRepository
import org.aals.family.chore.feature.auth.presentation.FakeTokenStorage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WelcomeViewModelTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var authRepository: FakeAuthRepository
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private lateinit var observeConnectivityUseCase: ObserveConnectivityUseCase
    private lateinit var viewModel: WelcomeViewModel

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        tokenStorage = FakeTokenStorage()
        connectivityRepository = FakeConnectivityRepository()
        observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository)
    }

    private fun createViewModel() {
        createViewModel(SavedStateHandle())
    }

    private fun createViewModel(savedStateHandle: SavedStateHandle) {
        viewModel = WelcomeViewModel(authRepository, AppPreferencesRepositoryImpl(tokenStorage), SessionRepositoryImpl(tokenStorage), observeConnectivityUseCase, Logger.withTag("Test"), savedStateHandle)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initialization loads server name from token storage`() = runTest {
        tokenStorage.saveServerName("Test Family")
        createViewModel()

        viewModel.state.test {
            assertThat((awaitItem() as WelcomeState.Content).serverName).isEqualTo("Test Family")
        }
    }

    @Test
    fun `single-device mode ignores the name of a server chosen before`() = runTest {
        tokenStorage.saveServerName("MyMac")
        tokenStorage.setOfflineMode(true)
        createViewModel()

        assertThat((viewModel.state.value as WelcomeState.Content).serverName).isEqualTo(null)
    }

    @Test
    fun `clicking setup new family sends NavigateToSetupFamily event`() = runTest {
        createViewModel()
        viewModel.events.test {
            viewModel.onAction(WelcomeAction.OnSetupNewFamilyClick)
            assertThat(awaitItem()).isEqualTo(WelcomeEvent.NavigateToSetupFamily)
        }
    }

    @Test
    fun `clicking join family sends NavigateToJoinFamily event`() = runTest {
        createViewModel()
        viewModel.events.test {
            viewModel.onAction(WelcomeAction.OnJoinFamilyClick)
            assertThat(awaitItem()).isEqualTo(WelcomeEvent.NavigateToJoinFamily)
        }
    }

    @Test
    fun `multi-device mode lists no families and joins by QR only`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.families = mutableListOf(org.aals.family.chore.core.domain.model.Family("f1", "Smiths"))
        createViewModel()

        val content = viewModel.state.value as WelcomeState.Content
        assertThat(content.families).isEqualTo(FamiliesState.NotListed)
        assertThat(content.canJoinFamily).isEqualTo(true)
        assertThat(authRepository.getFamiliesCalls).isEqualTo(0)
        viewModel.events.test {
            viewModel.onAction(WelcomeAction.OnFamilyClick(org.aals.family.chore.core.domain.model.Family("f1", "Smiths")))
            expectNoEvents()
        }
        assertThat(tokenStorage.getFamilyId()).isEqualTo(null)
    }

    @Test
    fun `joining is not offered before the mode is known`() {
        assertThat(WelcomeState.Content().canJoinFamily).isEqualTo(false)
    }

    @Test
    fun `a device that lost its pairing sees why`() = runTest {
        tokenStorage.setOfflineMode(false)
        createViewModel(SavedStateHandle(mapOf("pairingLost" to true)))

        val notice = (viewModel.state.value as WelcomeState.Content).notice as UiText.StringResource
        assertThat(notice.id).isEqualTo(Res.string.auth_pairing_lost)
    }

    @Test
    fun `no notice on a normal visit`() = runTest {
        createViewModel()
        assertThat((viewModel.state.value as WelcomeState.Content).notice).isEqualTo(null)
    }

    @Test
    fun `families load success exposes Loaded`() = runTest {
        tokenStorage.setOfflineMode(true)
        val family = org.aals.family.chore.core.domain.model.Family("f1", "Smiths")
        authRepository.families = mutableListOf(family)
        createViewModel()

        val content = viewModel.state.value as WelcomeState.Content
        assertThat(content.families).isEqualTo(FamiliesState.Loaded(listOf(family)))
        assertThat(content.canJoinFamily).isEqualTo(false)
    }

    @Test
    fun `families load failure exposes Error and keeps rest of content`() = runTest {
        tokenStorage.setOfflineMode(true)
        authRepository.error = org.aals.family.chore.core.domain.util.DataError.Network.NO_INTERNET
        createViewModel(SavedStateHandle(mapOf("pairingLost" to true)))

        val content = viewModel.state.value as WelcomeState.Content
        assertThat(content.families is FamiliesState.Error).isEqualTo(true)
        assertThat((content.notice as UiText.StringResource).id).isEqualTo(Res.string.auth_pairing_lost)
    }
}
