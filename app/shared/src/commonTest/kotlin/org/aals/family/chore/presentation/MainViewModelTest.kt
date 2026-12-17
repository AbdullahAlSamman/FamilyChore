package org.aals.family.chore.presentation

import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.data.repository.SessionRepositoryImpl
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.feature.auth.presentation.navigation.ModeSelectionRoute
import org.aals.family.chore.feature.auth.presentation.navigation.ServerDiscoveryRoute
import org.aals.family.chore.feature.auth.presentation.navigation.UserSelectionRoute
import org.aals.family.chore.feature.auth.presentation.navigation.WelcomeRoute
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

class RecordingLocaleApplier : org.aals.family.chore.core.domain.locale.AppLocaleApplier {
    val applied = mutableListOf<org.aals.family.chore.core.domain.model.AppLanguage>()
    override fun apply(language: org.aals.family.chore.core.domain.model.AppLanguage) { applied += language }
}

class RecordingSyncScheduler : org.aals.family.chore.core.domain.sync.BackgroundSyncScheduler {
    val scheduled = mutableListOf<String>()
    override fun schedule(familyId: String) { scheduled += familyId }
    var cancelCount = 0
    override fun cancel() { cancelCount++ }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var viewModel: MainViewModel
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private val localeApplier = RecordingLocaleApplier()
    private val syncScheduler = RecordingSyncScheduler()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tokenStorage = FakeTokenStorage()
        connectivityRepository = FakeConnectivityRepository()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() {
        viewModel = MainViewModel(AppPreferencesRepositoryImpl(tokenStorage), SessionRepositoryImpl(tokenStorage), localeApplier, syncScheduler, connectivityRepository)
    }

    @Test
    fun `initial state is loading`() = runTest {
        createViewModel()
        assertThat(viewModel.state.value).isInstanceOf(MainState.Loading::class)
    }

    @Test
    fun `navigates to ModeSelection when no mode chosen`() = runTest {
        tokenStorage.clear()
        
        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(ModeSelectionRoute))
        }
    }

    @Test
    fun `navigates to UserSelection when token exists`() = runTest {
        tokenStorage.saveToken("valid_token")
        tokenStorage.saveFamilyId("family_123")
        
        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(UserSelectionRoute(familyId = "family_123")))
        }
    }

    @Test
    fun `navigates to Welcome when offline mode chosen`() = runTest {
        tokenStorage.setOfflineMode(true)
        
        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(WelcomeRoute))
        }
    }

    @Test
    fun `navigates to Discovery Error when server unreachable`() = runTest {
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveServerUrl("http://localhost")
        connectivityRepository.healthResult = Result.Error(DataError.Network.SERVER_ERROR)
        
        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(ServerDiscoveryRoute(isErrorMode = true)))
        }
    }

    private class FakeTokenStorage : TokenStorage {
        private val _token = MutableStateFlow<String?>(null)
        private val _familyId = MutableStateFlow<String?>(null)
        private val _userId = MutableStateFlow<String?>(null)
        private val _serverUrl = MutableStateFlow<String?>(null)
        private val _serverName = MutableStateFlow<String?>(null)
        private val _language = MutableStateFlow<String?>(null)
        private val _lastSyncedAt = MutableStateFlow<Long?>(null)
        private val _isOfflineMode = MutableStateFlow<Boolean?>(null)

        override val token: Flow<String?> = _token
        override val familyId: Flow<String?> = _familyId
        override val userId: Flow<String?> = _userId
        override val serverUrl: Flow<String?> = _serverUrl
        override val serverName: Flow<String?> = _serverName
        override val language: Flow<String?> = _language
        override val lastSyncedAt: Flow<Long?> = _lastSyncedAt
        override val isOfflineMode: Flow<Boolean?> = _isOfflineMode

        override suspend fun saveToken(token: String) { _token.value = token }
        override suspend fun getToken(): String? = _token.value
        override suspend fun saveFamilyId(familyId: String) { _familyId.value = familyId }
        override suspend fun getFamilyId(): String? = _familyId.value
        override suspend fun saveUserId(userId: String) { _userId.value = userId }
        override suspend fun getUserId(): String? = _userId.value
        override suspend fun saveServerUrl(url: String) { _serverUrl.value = url }
        override suspend fun getServerUrl(): String? = _serverUrl.value
        override suspend fun saveServerName(name: String) { _serverName.value = name }
        override suspend fun getServerName(): String? = _serverName.value
        override suspend fun saveLanguage(languageCode: String) { _language.value = languageCode }
        override suspend fun getLanguage(): String? = _language.value
        override suspend fun saveLastSyncedAt(epochMillis: Long) { _lastSyncedAt.value = epochMillis }
        override suspend fun setOfflineMode(enabled: Boolean?) { _isOfflineMode.value = enabled }
        override suspend fun getOfflineMode(): Boolean? = _isOfflineMode.value
        override suspend fun clear() {
            _token.value = null
            _familyId.value = null
            _userId.value = null
            _serverUrl.value = null
            _serverName.value = null
            _language.value = null
        }

        override suspend fun clearAuth() {
            _token.value = null
            _userId.value = null
        }
    }

    private class FakeConnectivityRepository : ConnectivityRepository {
        var healthResult: Result<Unit, DataError.Network> = Result.Success(Unit)
        override val isServerReachable: Flow<Boolean> = MutableStateFlow(true)
        override suspend fun checkHealth(): Result<Unit, DataError.Network> = healthResult
    }

    @Test
    fun `token present schedules background sync`() = runTest {
        tokenStorage.saveToken("valid_token")
        tokenStorage.saveFamilyId("family_123")

        createViewModel()
        advanceUntilIdle()

        assertThat(syncScheduler.scheduled).isEqualTo(listOf("family_123"))
    }

    @Test
    fun `logout with known family clears auth and navigates to user selection`() = runTest {
        tokenStorage.saveToken("valid_token")
        tokenStorage.saveFamilyId("family_123")
        createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.onLogout(familyId = null)
            advanceUntilIdle()
            assertThat(awaitItem()).isEqualTo(MainEvent.NavigateToUserSelection("family_123"))
        }
        assertThat(tokenStorage.getToken()).isEqualTo(null)
        // Family is kept, so its background sync keeps running.
        assertThat(syncScheduler.cancelCount).isEqualTo(0)
    }

    @Test
    fun `logout without family clears everything and navigates to auth`() = runTest {
        createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.onLogout(familyId = null)
            advanceUntilIdle()
            assertThat(awaitItem()).isEqualTo(MainEvent.NavigateToAuth)
        }
        assertThat(syncScheduler.cancelCount).isEqualTo(1)
    }

    @Test
    fun `language change is applied through locale applier`() = runTest {
        createViewModel()
        advanceUntilIdle()

        viewModel.setLanguage(org.aals.family.chore.core.domain.model.AppLanguage.ARABIC)
        advanceUntilIdle()

        assertThat(localeApplier.applied.last()).isEqualTo(org.aals.family.chore.core.domain.model.AppLanguage.ARABIC)
    }
}
