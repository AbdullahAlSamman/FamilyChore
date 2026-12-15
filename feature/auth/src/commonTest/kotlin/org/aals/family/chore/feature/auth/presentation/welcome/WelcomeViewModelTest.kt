package org.aals.family.chore.feature.auth.presentation.welcome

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
        viewModel = WelcomeViewModel(authRepository, AppPreferencesRepositoryImpl(tokenStorage), SessionRepositoryImpl(tokenStorage), observeConnectivityUseCase, Logger.withTag("Test"))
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
    fun `families load success exposes Loaded`() = runTest {
        val family = org.aals.family.chore.core.domain.model.Family("f1", "Smiths")
        authRepository.families = mutableListOf(family)
        createViewModel()

        val content = viewModel.state.value as WelcomeState.Content
        assertThat(content.families).isEqualTo(FamiliesState.Loaded(listOf(family)))
    }

    @Test
    fun `families load failure exposes Error and keeps rest of content`() = runTest {
        authRepository.error = org.aals.family.chore.core.domain.util.DataError.Network.NO_INTERNET
        tokenStorage.saveServerName("Home")
        createViewModel()

        val content = viewModel.state.value as WelcomeState.Content
        assertThat(content.families is FamiliesState.Error).isEqualTo(true)
        assertThat(content.serverName).isEqualTo("Home")
    }
}
