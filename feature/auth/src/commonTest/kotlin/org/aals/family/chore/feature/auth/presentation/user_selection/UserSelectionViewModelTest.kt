package org.aals.family.chore.feature.auth.presentation.user_selection

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.auth_invite_invalid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText
import org.aals.family.chore.feature.auth.presentation.FakeAuthRepository
import org.aals.family.chore.feature.auth.presentation.FakeConnectivityRepository
import org.aals.family.chore.feature.auth.presentation.FakeTokenStorage
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.model.Chore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import kotlinx.coroutines.flow.emptyFlow
import familychore.core.generated.resources.auth_sign_in_again
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserSelectionViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var viewModel: UserSelectionViewModel
    private lateinit var authRepository: FakeAuthRepository
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var observeConnectivityUseCase: ObserveConnectivityUseCase
    private val profilePictureRepository = FakeProfilePictureRepository()
    private val now = 1_700_000_000_000L
    private val timeProvider = object : TimeProvider { override fun now() = now }
    private val pairingToken = "test_pairing_token"

    private fun choreGeneration() =
        ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        connectivityRepository = FakeConnectivityRepository()
        tokenStorage = FakeTokenStorage()
        observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a refused saved sign-in is explained over reloads until a profile is picked`() = runTest {
        val parent = User("1", "f1", "Mum", UserRole.PARENT)
        authRepository.users.add(parent)
        val viewModel = familyViewModel(signInAgain = true)
        fun error() = ((viewModel.state.value as UserSelectionState.Success).error as? UiText.StringResource)?.id
        assertThat(error()).isEqualTo(Res.string.auth_sign_in_again)

        connectivityRepository.isServerReachableFlow.value = false
        connectivityRepository.isServerReachableFlow.value = true
        assertThat(error()).isEqualTo(Res.string.auth_sign_in_again)

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(parent))
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingConfirmed("1"))
        }
        assertThat(error()).isEqualTo(null)
    }

    @Test
    fun `initialization loads users`() = runTest {
        val users = listOf(User("1", "f1", "Child 1", UserRole.CHILD, 0))
        authRepository.users.addAll(users)
        
        viewModel = UserSelectionViewModel(
            authRepository,
            FakeChoreRepository(),
            observeConnectivityUseCase,
            SavedStateHandle(mapOf("pairingToken" to pairingToken)),
            profilePictureRepository,
            FilterChoresForUserUseCase(),
            choreGeneration(),
            timeProvider,
            Logger.withTag("Test")
        )

        viewModel.state.test {
            // With UnconfinedTestDispatcher, the init block runs immediately.
            // We expect the final Success state.
            assertThat(awaitItem()).isEqualTo(UserSelectionState.Success(users, isFromDiscovery = true))
        }
    }

    @Test
    fun `clicking user confirms pairing and sends event`() = runTest {
        val user = User("1", "f1", "Child 1", UserRole.CHILD, 0)
        authRepository.users.add(user)
        viewModel = UserSelectionViewModel(
            authRepository,
            FakeChoreRepository(),
            observeConnectivityUseCase,
            SavedStateHandle(mapOf("pairingToken" to pairingToken)),
            profilePictureRepository,
            FilterChoresForUserUseCase(),
            choreGeneration(),
            timeProvider,
            Logger.withTag("Test")
        )

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(user))
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingConfirmed(user.id))
        }
    }

    private val choreRepository = FakeChoreRepository()

    private fun familyViewModel(signInAgain: Boolean = false) = UserSelectionViewModel(
        authRepository,
        choreRepository,
        observeConnectivityUseCase,
        SavedStateHandle(mapOf("familyId" to "f1", "signInAgain" to signInAgain)),
        profilePictureRepository,
        FilterChoresForUserUseCase(),
        choreGeneration(),
        timeProvider,
        Logger.withTag("Test")
    )

    @Test
    fun `opening the family list signs out a session left from before`() = runTest {
        viewModel = familyViewModel()
        assertThat(authRepository.signOutCalls).isEqualTo(1)
    }

    @Test
    fun `an invite made for one member confirms that member directly`() = runTest {
        val parent = User("p1", "f1", "Mum", UserRole.PARENT, 0)
        val child = User("c1", "f1", "Kid", UserRole.CHILD, 0, requiresPin = true)
        authRepository.users.addAll(listOf(parent, child))

        viewModel = UserSelectionViewModel(
            authRepository,
            FakeChoreRepository(),
            observeConnectivityUseCase,
            SavedStateHandle(mapOf("pairingToken" to pairingToken, "invitedUserId" to "c1")),
            profilePictureRepository,
            FilterChoresForUserUseCase(),
            choreGeneration(),
            timeProvider,
            Logger.withTag("Test")
        )

        viewModel.events.test {
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingConfirmed("c1"))
        }
        assertThat(authRepository.confirmedUserIds).isEqualTo(listOf("c1"))
        // Joining by invite is not a sign-out of anyone.
        assertThat(authRepository.signOutCalls).isEqualTo(0)
    }

    private fun UiText?.resource() = (this as UiText.StringResource).id

    private fun invitedViewModel() = UserSelectionViewModel(
        authRepository,
        FakeChoreRepository(),
        observeConnectivityUseCase,
        SavedStateHandle(mapOf("pairingToken" to pairingToken)),
        profilePictureRepository,
        FilterChoresForUserUseCase(),
        choreGeneration(),
        timeProvider,
        Logger.withTag("Test")
    )

    @Test
    fun `an expired or used invite is named as the reason`() = runTest {
        authRepository.error = DataError.Network.VALIDATION_ERROR

        viewModel = invitedViewModel()

        val state = viewModel.state.value as UserSelectionState.Error
        assertThat(state.message.resource()).isEqualTo(Res.string.auth_invite_invalid)
    }

    @Test
    fun `an invite that expires before a member is picked is named as the reason`() = runTest {
        val child = User("c1", "f1", "Kid", UserRole.CHILD, 0)
        authRepository.users.add(child)
        viewModel = invitedViewModel()

        authRepository.error = DataError.Network.VALIDATION_ERROR
        viewModel.onAction(UserSelectionAction.OnUserClick(child))

        val state = viewModel.state.value as UserSelectionState.Success
        assertThat(state.error.resource()).isEqualTo(Res.string.auth_invite_invalid)
    }

    @Test
    fun `joining without a connection keeps the connection message`() = runTest {
        authRepository.error = DataError.Network.NO_INTERNET

        viewModel = invitedViewModel()

        val state = viewModel.state.value as UserSelectionState.Error
        assertThat(state.message.resource()).isEqualTo(DataError.Network.NO_INTERNET.toUiText().resource())
    }

    @Test
    fun `a refused device credential reports the pairing as lost`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.error = DataError.Network.UNAUTHORIZED

        viewModel = familyViewModel()

        viewModel.events.test {
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingLost)
        }
    }

    @Test
    fun `other load failures stay on the error screen`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.error = DataError.Network.SERVER_ERROR

        viewModel = familyViewModel()

        viewModel.events.test { expectNoEvents() }
        assertThat(viewModel.state.value is UserSelectionState.Error).isEqualTo(true)
    }

    @Test
    fun `a child without a PIN opens the dashboard directly while the server is reachable`() = runTest {
        tokenStorage.setOfflineMode(false)
        val child = User("1", "f1", "Child 1", UserRole.CHILD, 0, requiresPin = false)
        authRepository.users.add(child)
        viewModel = familyViewModel()

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(child))
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PinVerified(UserRole.CHILD))
        }
        assertThat(authRepository.selectedUserIds).isEqualTo(listOf(child.id))
    }

    @Test
    fun `a child the server says has a PIN goes to the PIN screen`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.selectUserError = DataError.Network.FORBIDDEN
        val child = User("1", "f1", "Child 1", UserRole.CHILD, 0, requiresPin = false)
        authRepository.users.add(child)
        viewModel = familyViewModel()

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(child))
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingConfirmed(child.id))
        }
    }

    @Test
    fun `a failed PIN-less sign-in stays on the list with an error`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.selectUserError = DataError.Network.SERVER_ERROR
        val child = User("1", "f1", "Child 1", UserRole.CHILD, 0, requiresPin = false)
        authRepository.users.add(child)
        viewModel = familyViewModel()

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(child))
            expectNoEvents()
        }
        val state = viewModel.state.value as UserSelectionState.Success
        assertThat((state.error as UiText.StringResource).id)
            .isEqualTo((DataError.Network.SERVER_ERROR.toUiText() as UiText.StringResource).id)
    }

    // The server returns while the screen is open (#45)

    private val child = User("1", "f1", "Child 1", UserRole.CHILD, 0)
    private fun shown() = viewModel.state.value as UserSelectionState.Success

    @Test
    fun `the list reloads by itself when the server returns`() = runTest {
        connectivityRepository.isServerReachableFlow.value = false
        authRepository.users.add(child)
        viewModel = familyViewModel()
        authRepository.users = mutableListOf(child, User("2", "f1", "Child 2", UserRole.CHILD, 0))

        connectivityRepository.isServerReachableFlow.value = true

        assertThat(shown().users.map { it.id }).isEqualTo(listOf("1", "2"))
        assertThat(authRepository.getFamilyMembersCalls).isEqualTo(2)
    }

    @Test
    fun `an error screen recovers by itself when the server returns`() = runTest {
        connectivityRepository.isServerReachableFlow.value = false
        authRepository.error = DataError.Network.NO_INTERNET
        viewModel = familyViewModel()
        assertThat(viewModel.state.value is UserSelectionState.Error).isEqualTo(true)

        authRepository.error = null
        authRepository.users.add(child)
        connectivityRepository.isServerReachableFlow.value = true

        assertThat(shown().users).isEqualTo(listOf(child))
    }

    @Test
    fun `a failed reload keeps the list and its badges on screen`() = runTest {
        connectivityRepository.isServerReachableFlow.value = false
        authRepository.users.add(child)
        choreRepository.familyChores.value = listOf(
            Chore("c1", "f1", "Dishes", null, 5, ChoreStatus.PENDING, "1", "p1", 1L, 1L)
        )
        viewModel = familyViewModel()

        authRepository.error = DataError.Network.SERVER_ERROR
        connectivityRepository.isServerReachableFlow.value = true

        assertThat(authRepository.getFamilyMembersCalls).isEqualTo(2)
        assertThat(shown().users).isEqualTo(listOf(child))
        assertThat(shown().pendingCounts).isEqualTo(mapOf("1" to 1))
    }

    @Test
    fun `badges count only what a child can do today and what waits for a parent`() = runTest {
        val today = startOfTodayEpochMillis(now)
        val day = 86_400_000L
        fun chore(id: String, status: ChoreStatus = ChoreStatus.PENDING, due: Long? = null, parent: String? = null, recurrence: Recurrence = Recurrence.NONE, assignedTo: String = "1") =
            Chore(id, "f1", id, null, 5, status, assignedTo, "p1", 1L, 1L, dueDate = due, parentChoreId = parent, recurrence = recurrence)
        authRepository.users.addAll(listOf(child, User("p1", "f1", "Mum", UserRole.PARENT, 0)))
        choreRepository.familyChores.value = listOf(
            chore("daily", recurrence = Recurrence.DAILY),
            chore("dailyToday", due = today, parent = "daily", recurrence = Recurrence.DAILY),
            chore("dailyTomorrow", due = today + day + day / 2, parent = "daily", recurrence = Recurrence.DAILY),
            chore("started", ChoreStatus.IN_PROGRESS),
            chore("nextWeek", due = today + 7 * day),
            chore("waiting", ChoreStatus.PENDING_APPROVAL),
            chore("sibling", assignedTo = "2"),
        )

        viewModel = familyViewModel()

        assertThat(shown().pendingCounts).isEqualTo(mapOf("1" to 2, "p1" to 1))
    }

    private fun dailyTemplate() = Chore("daily", "f1", "Dishes", null, 5, ChoreStatus.PENDING, "1", "p1", 1L, 1L, recurrence = Recurrence.DAILY)

    @Test
    fun `in single-device mode a new daily chore counts before anyone opens a dashboard`() = runTest {
        tokenStorage.setOfflineMode(true)
        authRepository.users.add(child)
        choreRepository.familyChores.value = listOf(dailyTemplate())

        viewModel = familyViewModel()

        assertThat(shown().pendingCounts).isEqualTo(mapOf("1" to 1))
    }

    @Test
    fun `with a server the list creates no instances itself`() = runTest {
        tokenStorage.setOfflineMode(false)
        authRepository.users.add(child)
        choreRepository.familyChores.value = listOf(dailyTemplate())

        viewModel = familyViewModel()

        assertThat(choreRepository.familyChores.value).isEqualTo(listOf(dailyTemplate()))
    }

    @Test
    fun `a reload waits until the old session has ended`() = runTest {
        connectivityRepository.isServerReachableFlow.value = false
        authRepository.signOutGate = CompletableDeferred()
        viewModel = familyViewModel()

        connectivityRepository.isServerReachableFlow.value = true
        assertThat(authRepository.getFamilyMembersCalls).isEqualTo(0)

        authRepository.signOutGate?.complete(Unit)
        assertThat(authRepository.getFamilyMembersCalls).isEqualTo(1)
    }

    @Test
    fun `single-device mode does not reload`() = runTest {
        tokenStorage.setOfflineMode(true)
        connectivityRepository.isServerReachableFlow.value = false
        viewModel = familyViewModel()

        connectivityRepository.isServerReachableFlow.value = true

        assertThat(authRepository.getFamilyMembersCalls).isEqualTo(1)
    }

    @Test
    fun `a saved child without a PIN still goes to the PIN screen while the server is down`() = runTest {
        tokenStorage.setOfflineMode(false)
        connectivityRepository.isServerReachableFlow.value = false
        val child = User("1", "f1", "Child 1", UserRole.CHILD, 0, requiresPin = false)
        authRepository.users.add(child)
        viewModel = familyViewModel()

        viewModel.events.test {
            viewModel.onAction(UserSelectionAction.OnUserClick(child))
            assertThat(awaitItem()).isEqualTo(UserSelectionEvent.PairingConfirmed(child.id))
        }
    }
}

class FakeChoreRepository : ChoreRepository {
    val familyChores = MutableStateFlow<List<Chore>>(emptyList())
    override fun getChoresForFamily(familyId: String): Flow<List<Chore>> = familyChores
    override fun getChoresForUser(userId: String): Flow<List<Chore>> = emptyFlow()
    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        familyChores.value += chore
        return Result.Success(Unit)
    }
    override suspend fun updateChoreStatus(familyId: String, choreId: String, newStatus: org.aals.family.chore.core.domain.model.ChoreStatus, adminId: String?): Result<Unit, DataError> = Result.Success(Unit)
    override suspend fun syncChores(familyId: String): Result<Unit, DataError> = Result.Success(Unit)
    override fun observeRemoteChanges(familyId: String): Flow<org.aals.family.chore.core.domain.model.RemoteChange> = emptyFlow()
    override val refusedChanges: Flow<org.aals.family.chore.core.domain.model.RefusedChange> = emptyFlow()
    override suspend fun uploadPhotoProof(familyId: String, choreId: String, fileName: String, photoBytes: ByteArray): Result<String, DataError> = Result.Success("fileId")
    override suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun downloadPhotoProof(familyId: String, choreId: String, proofFileId: String): Result<ByteArray, DataError> = Result.Success(ByteArray(0))
    override suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError> = Result.Success("/temp/fake.jpg")
    override suspend fun clearTempChoreImage(filePath: String) {}
    override suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> = Result.Success(Unit)
}

private class FakeProfilePictureRepository : ProfilePictureRepository {
    override suspend fun getProfilePicture(userId: String): String? = null
    override suspend fun saveCustomPicture(userId: String, imageBytes: ByteArray): EmptyResult<DataError.Local> = Result.Success(Unit)
    override suspend fun savePreset(userId: String, presetKey: String): EmptyResult<DataError.Local> = Result.Success(Unit)
}
