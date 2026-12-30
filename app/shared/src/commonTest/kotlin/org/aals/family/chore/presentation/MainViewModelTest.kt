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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.model.UserSession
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
    private lateinit var authRepository: FakeAuthRepository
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
        authRepository = FakeAuthRepository(tokenStorage)
        viewModel = MainViewModel(AppPreferencesRepositoryImpl(tokenStorage), SessionRepositoryImpl(tokenStorage), authRepository, localeApplier, syncScheduler, connectivityRepository)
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
        tokenStorage.saveDeviceToken("device_token")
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
            assertThat(awaitItem()).isEqualTo(MainState.Success(WelcomeRoute()))
        }
    }

    @Test
    fun `background sync starts once the device is paired - without a relaunch`() = runTest {
        tokenStorage.setOfflineMode(false)
        createViewModel()
        advanceUntilIdle()
        assertThat(syncScheduler.scheduled).isEqualTo(emptyList())

        tokenStorage.saveFamilyId("family_123")
        viewModel.onOnboardingComplete()
        advanceUntilIdle()

        assertThat(syncScheduler.scheduled).isEqualTo(listOf("family_123"))
    }

    @Test
    fun `background sync never starts in single-device mode or without a family`() = runTest {
        tokenStorage.setOfflineMode(true)
        tokenStorage.saveFamilyId("family_123")
        createViewModel()
        viewModel.onOnboardingComplete()
        advanceUntilIdle()

        tokenStorage.clear()
        tokenStorage.setOfflineMode(false)
        viewModel.onOnboardingComplete()
        advanceUntilIdle()

        assertThat(syncScheduler.scheduled).isEqualTo(emptyList())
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
        private var deviceToken: String? = null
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
        override val isViewOnly: Flow<Boolean> = combine(_userId, _token, _isOfflineMode) { user, token, offline ->
            user != null && token == null && offline != true
        }.distinctUntilChanged()

        override suspend fun saveToken(token: String) { _token.value = token }
        override suspend fun getToken(): String? = _token.value
        override suspend fun saveSession(session: UserSession) {
            saveToken(session.token)
            saveUserId(session.userId)
        }
        override suspend fun getSession(): UserSession? {
            return UserSession(getToken() ?: return null, getUserId() ?: return null)
        }
        override suspend fun saveViewOnlyUser(userId: String) {
            _token.value = null
            saveUserId(userId)
        }
        override suspend fun saveDeviceToken(token: String) { deviceToken = token }
        override suspend fun getDeviceToken(): String? = deviceToken
        override suspend fun saveFamilyId(familyId: String) { _familyId.value = familyId }
        override suspend fun getFamilyId(): String? = _familyId.value
        override suspend fun saveUserId(userId: String) { _userId.value = userId }
        override suspend fun getUserId(): String? = _userId.value
        override suspend fun saveServerUrl(url: String) {
            _serverUrl.value = url
            storedServerId = null
        }
        var storedServerId: String? = null
        override suspend fun getServerId(): String? = storedServerId
        override suspend fun learnServerId(url: String, serverId: String) {
            if (getServerUrl() == url && storedServerId == null) storedServerId = serverId
        }
        override suspend fun moveServer(serverId: String, url: String): Boolean {
            if (storedServerId != serverId) return false
            _serverUrl.value = url
            return true
        }
        override suspend fun getServerUrl(): String? = _serverUrl.value
        override suspend fun saveServerName(name: String?) { _serverName.value = name }
        override suspend fun getServerName(): String? = _serverName.value
        override suspend fun saveLanguage(languageCode: String) { _language.value = languageCode }
        override suspend fun getLanguage(): String? = _language.value
        override suspend fun saveLastSyncedAt(epochMillis: Long) { _lastSyncedAt.value = epochMillis }
        override suspend fun setOfflineMode(enabled: Boolean?) { _isOfflineMode.value = enabled }
        override suspend fun getOfflineMode(): Boolean? = _isOfflineMode.value
        override suspend fun clear() {
            _token.value = null
            deviceToken = null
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

        override suspend fun clearPairing() {
            clearAuth()
            deviceToken = null
            _familyId.value = null
            _lastSyncedAt.value = null
        }
    }

    /** Only [signOut] and [leaveFamily] are used by [MainViewModel]; they work like the real repository. */
    private class FakeAuthRepository(private val tokenStorage: TokenStorage) : AuthRepository {
        var signOutCalls = 0
        override suspend fun signOut() {
            signOutCalls++
            tokenStorage.clearAuth()
        }
        override suspend fun leaveFamily() = tokenStorage.clearPairing()
        override suspend fun renewSession() = org.aals.family.chore.core.domain.model.SessionRenewal.NotNeeded
        private val unused: Result.Error<DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
        override suspend fun createFamily(familyName: String, parentNickname: String, pin: String) = unused
        override suspend fun getFamilies() = unused
        override suspend fun generatePairingToken(familyId: String) = unused
        override suspend fun getInviteStatus(familyId: String, pairingToken: String) = unused
        override suspend fun getPairingUsers(pairingToken: String) = unused
        override suspend fun getFamilyMembers(familyId: String) = unused
        override fun observeFamilyMembers(familyId: String) = MutableStateFlow(emptyList<org.aals.family.chore.core.domain.model.User>())
        override suspend fun getSavedFamilyMembers(familyId: String) = emptyList<org.aals.family.chore.core.domain.model.User>()
        override suspend fun confirmPairing(pairingToken: String, userId: String) = unused
        override suspend fun setupPin(userId: String, pin: String) = unused
        override suspend fun verifyPin(userId: String, pin: String) = unused
        override suspend fun addFamilyMember(familyId: String, nickname: String, role: UserRole, pin: String?, requiresPin: Boolean) = unused
        override suspend fun updateUserPinRequirement(userId: String, requiresPin: Boolean) = unused
        override suspend fun getUser(userId: String) = unused
        override suspend fun selectUser(userId: String) = unused
        override suspend fun getCurrentUser() = unused
    }

    private class FakeConnectivityRepository : ConnectivityRepository {
        var healthResult: Result<Unit, DataError.Network> = Result.Success(Unit)
        override val isServerReachable: Flow<Boolean> = MutableStateFlow(true)
        override suspend fun checkHealth(): Result<Unit, DataError.Network> = healthResult
    }

    @Test
    fun `token present schedules background sync`() = runTest {
        tokenStorage.saveDeviceToken("device_token")
        tokenStorage.saveToken("valid_token")
        tokenStorage.saveFamilyId("family_123")

        createViewModel()
        advanceUntilIdle()

        assertThat(syncScheduler.scheduled).isEqualTo(listOf("family_123"))
    }

    @Test
    fun `a sign-in the server no longer accepts leads to user selection with the reason`() = runTest {
        tokenStorage.saveFamilyId("family_123")
        createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.onLogout(familyId = "family_123", signInAgain = true)
            advanceUntilIdle()
            assertThat(awaitItem()).isEqualTo(MainEvent.NavigateToUserSelection("family_123", signInAgain = true))
        }
    }

    @Test
    fun `logout with known family signs out and navigates to user selection`() = runTest {
        tokenStorage.saveDeviceToken("device_token")
        tokenStorage.saveToken("valid_token")
        tokenStorage.saveFamilyId("family_123")
        createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.onLogout(familyId = null)
            advanceUntilIdle()
            assertThat(awaitItem()).isEqualTo(MainEvent.NavigateToUserSelection("family_123"))
        }
        assertThat(authRepository.signOutCalls).isEqualTo(1)
        assertThat(tokenStorage.getToken()).isEqualTo(null)
        assertThat(tokenStorage.getDeviceToken()).isEqualTo("device_token")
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
    fun `paired install without a device credential is unpaired and sent to Welcome`() = runTest {
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveServerUrl("http://localhost")
        tokenStorage.saveToken("dummy-jwt")
        tokenStorage.saveFamilyId("family_123")
        tokenStorage.saveUserId("user_1")

        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(WelcomeRoute(pairingLost = true)))
        }
        assertThat(tokenStorage.getToken()).isEqualTo(null)
        assertThat(tokenStorage.getFamilyId()).isEqualTo(null)
        assertThat(tokenStorage.getUserId()).isEqualTo(null)
        assertThat(syncScheduler.scheduled).isEqualTo(emptyList())
        assertThat(syncScheduler.cancelCount).isEqualTo(1)
    }

    @Test
    fun `lost pairing unpairs the device and goes to Welcome`() = runTest {
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveDeviceToken("device_token")
        tokenStorage.saveFamilyId("family_123")
        createViewModel()
        advanceUntilIdle()

        viewModel.events.test {
            viewModel.onPairingLost()
            advanceUntilIdle()
            assertThat(awaitItem()).isEqualTo(MainEvent.NavigateToWelcome(pairingLost = true))
        }
        assertThat(tokenStorage.getDeviceToken()).isEqualTo(null)
        assertThat(tokenStorage.getFamilyId()).isEqualTo(null)
        assertThat(syncScheduler.cancelCount).isEqualTo(1)
    }

    @Test
    fun `offline mode family needs no device credential`() = runTest {
        tokenStorage.setOfflineMode(true)
        tokenStorage.saveFamilyId("family_123")

        createViewModel()
        advanceUntilIdle()

        viewModel.state.test {
            assertThat(awaitItem()).isEqualTo(MainState.Success(UserSelectionRoute(familyId = "family_123")))
        }
        assertThat(tokenStorage.getFamilyId()).isEqualTo("family_123")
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
