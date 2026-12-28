package org.aals.family.chore.feature.dashboard.presentation

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.connectivity_action_blocked
import familychore.core.generated.resources.connectivity_back_online
import familychore.core.generated.resources.dashboard_members_refresh_failed
import familychore.core.generated.resources.sync_refused_chore_create
import familychore.core.generated.resources.sync_refused_chore_picture
import familychore.core.generated.resources.sync_refused_points
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.formatSyncTime
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.navigation.BehaviorRoute
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Multi-device dashboards while the paired server is unreachable: no crash, cached data, writes paused, recovery. */
@OptIn(ExperimentalCoroutinesApi::class)
class DashboardDisconnectedTest {

    private val rewardRepository = FakeRewardRepository()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var authRepository: FakeAuthRepository
    private lateinit var transactionRepository: FakeTransactionRepository
    private lateinit var choreRepository: FakeChoreRepository
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var timeProvider: FakeTimeProvider
    private lateinit var behaviorRepository: FakeBehaviorRepository

    private val parent = User("parent1", "family1", "Parent", UserRole.PARENT)
    private val child = User("child1", "family1", "Alice", UserRole.CHILD, 100)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        transactionRepository = FakeTransactionRepository()
        choreRepository = FakeChoreRepository()
        connectivityRepository = FakeConnectivityRepository()
        tokenStorage = FakeTokenStorage()
        timeProvider = FakeTimeProvider()
        behaviorRepository = FakeBehaviorRepository()
        authRepository.familyMembers = mutableListOf(parent, child)
        tokenStorage.isOfflineMode.value = false
        tokenStorage.token.value = "session"
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun parentViewModel(): ParentDashboardViewModel {
        authRepository.currentUser = parent
        tokenStorage.userId.value = parent.id
        return ParentDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository),
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            profilePictureRepository = FakeProfilePictureRepository(),
            behaviorRepository = behaviorRepository,
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, behaviorRepository, rewardRepository, authRepository, tokenStorage),
            hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
            logger = Logger.withTag("DashboardDisconnectedTest"),
            timeProvider = timeProvider,
        )
    }

    private fun childViewModel(): ChildDashboardViewModel {
        authRepository.currentUser = child
        tokenStorage.userId.value = child.id
        return ChildDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository),
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, behaviorRepository, rewardRepository, authRepository, tokenStorage),
            logger = Logger.withTag("DashboardDisconnectedTest"),
            timeProvider = timeProvider,
        )
    }

    private fun chore(id: String, status: ChoreStatus) = Chore(
        id = id, familyId = "family1", name = "Chore $id", description = null, points = 10,
        status = status, assignedTo = child.id, createdBy = parent.id, createdAt = 1000L, updatedAt = 1000L,
    )

    private fun ParentDashboardViewModel.success() = state.value as DashboardState.Success<ParentRoleState>
    private fun ChildDashboardViewModel.success() = state.value as DashboardState.Success<ChildRoleState>

    @Test
    fun `a dropped chore socket keeps the dashboard alive and Room updates flowing`() = runTest {
        choreRepository.remoteChanges = flow { throw IllegalStateException("EOFException: socket closed") }

        val viewModel = parentViewModel()
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))

        val state = viewModel.success()
        assertThat(state.shared.chores.map { it.id }).isEqualTo(listOf("c1"))
    }

    @Test
    fun `a new connection pulls everything it may have missed`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>(extraBufferCapacity = 8)
        choreRepository.remoteChanges = remote
        parentViewModel()
        fun syncs() = listOf(choreRepository.syncCount, transactionRepository.syncCount, behaviorRepository.syncCount)
        assertThat(syncs()).isEqualTo(listOf(1, 1, 1))

        remote.emit(RemoteChange.Subscribed)

        assertThat(syncs()).isEqualTo(listOf(2, 2, 2))
    }

    @Test
    fun `a member added on another device appears without a reload and points stay`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>(extraBufferCapacity = 8)
        choreRepository.remoteChanges = remote
        transactionRepository.transactions.value = listOf(
            Transaction("t1", "family1", child.id, parent.id, 7, TransactionType.BONUS, 1L, "Kind")
        )
        val viewModel = parentViewModel()
        val userLoads = authRepository.getCurrentUserCalls
        val added = User("child2", "family1", "Omar", UserRole.CHILD)
        authRepository.familyMembers = mutableListOf(parent, child.copy(requiresPin = false), added)

        remote.emit(RemoteChange.Members)

        val members = viewModel.success().shared.familyMembers
        assertThat(members.map { it.id }).isEqualTo(listOf(parent.id, child.id, added.id))
        assertThat(members.map { it.points }).isEqualTo(listOf(0, 7, 0))
        assertThat(members[1].requiresPin).isFalse()
        assertThat(authRepository.getCurrentUserCalls).isEqualTo(userLoads)
    }

    @Test
    fun `the first child added on another device becomes the assignee and gets a badge`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>(extraBufferCapacity = 8)
        choreRepository.remoteChanges = remote
        authRepository.familyMembers = mutableListOf(parent)
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))
        val viewModel = parentViewModel()
        assertThat(viewModel.success().role.selectedAssigneeId).isNull()

        authRepository.familyMembers = mutableListOf(parent, child)
        remote.emit(RemoteChange.Members)

        assertThat(viewModel.success().role.selectedAssigneeId).isEqualTo(child.id)
        assertThat(viewModel.success().role.behaviorChildId).isEqualTo(child.id)
        assertThat(viewModel.success().shared.pendingCounts[child.id]).isEqualTo(1)
    }

    @Test
    fun `a ledger change on another device pulls the points`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>(extraBufferCapacity = 8)
        choreRepository.remoteChanges = remote
        childViewModel()
        val syncsOnLoad = transactionRepository.syncCount

        remote.emit(RemoteChange.Chore)
        assertThat(transactionRepository.syncCount).isEqualTo(syncsOnLoad)

        remote.emit(RemoteChange.Ledger)
        assertThat(transactionRepository.syncCount).isEqualTo(syncsOnLoad + 1)
    }

    @Test
    fun `a ledger pull that throws keeps the dashboard and Room updates alive`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>(extraBufferCapacity = 8)
        choreRepository.remoteChanges = remote
        val viewModel = parentViewModel()
        transactionRepository.onSync = { throw IllegalStateException("database closed") }

        remote.emit(RemoteChange.Ledger)
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))

        assertThat(viewModel.success().shared.chores.map { it.id }).isEqualTo(listOf("c1"))
    }

    @Test
    fun `a failed member refresh keeps the members on screen and says so`() = runTest {
        val viewModel = parentViewModel()
        val before = viewModel.success().shared.familyMembers
        assertThat(before.isEmpty()).isFalse()
        authRepository.membersError = DataError.Network.SERVER_ERROR

        viewModel.events.test {
            viewModel.onAction(DashboardAction.Refresh)
            assertThat(awaitItem()).isMessage(Res.string.dashboard_members_refresh_failed)
        }
        assertThat(viewModel.success().shared.familyMembers).isEqualTo(before)
        assertThat(viewModel.success().shared.isRefreshing).isFalse()
    }

    @Test
    fun `members that never loaded come from this device`() = runTest {
        authRepository.membersError = DataError.Network.SERVER_ERROR
        authRepository.savedMembers = listOf(parent, child)

        val viewModel = parentViewModel()

        assertThat(viewModel.success().shared.familyMembers.map { it.id }).isEqualTo(listOf(parent.id, child.id))
    }

    @Test
    fun `disconnected server shows banner state and pauses changes`() = runTest {
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        val shared = viewModel.success().shared
        assertThat(shared.isDisconnected).isTrue()
        assertThat(shared.canModify).isFalse()
        assertThat(shared.canInvite).isTrue()
    }

    @Test
    fun `single-device offline mode never counts as disconnected`() = runTest {
        tokenStorage.isOfflineMode.value = true
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        val shared = viewModel.success().shared
        assertThat(shared.isDisconnected).isFalse()
        assertThat(shared.canModify).isTrue()
        assertThat(shared.canInvite).isFalse()
    }

    @Test
    fun `parent approve is rejected with a message while disconnected`() = runTest {
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        viewModel.events.test {
            viewModel.onAction(DashboardAction.ApproveChore("c1"))
            val event = awaitItem()
            assertThat(event).isMessage(Res.string.connectivity_action_blocked)
        }
        assertThat(choreRepository.chores.value.single().status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(transactionRepository.addedTransactions).isEqualTo(emptyList())
    }

    @Test
    fun `behavior changes are blocked while disconnected`() = runTest {
        val item = BehaviorItem("b1", "family1", "Lying", -5, 1L)
        val viewModel = parentViewModel()
        viewModel.onAction(BehaviorAction.OpenGive(item))
        connectivityRepository.isServerReachable.value = false

        val blocked = listOf(
            BehaviorAction.ConfirmGive, BehaviorAction.OpenGive(item), BehaviorAction.OpenGiveBack("t1"), BehaviorAction.ConfirmGiveBack,
            BehaviorAction.OpenAdd, BehaviorAction.OpenEdit(item), BehaviorAction.OpenRemove(item),
            BehaviorAction.SaveBehavior, BehaviorAction.ConfirmRemove
        )
        viewModel.events.test {
            blocked.forEach {
                viewModel.onAction(it)
                assertThat(awaitItem()).isMessage(Res.string.connectivity_action_blocked)
            }
        }
        assertThat(transactionRepository.addedTransactions).isEqualTo(emptyList())
        // Closing the dialog and looking at a child still work.
        viewModel.onAction(BehaviorAction.DismissDialog)
        assertThat(viewModel.success().role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `reward changes of both roles are blocked while disconnected`() = runTest {
        val reward = Reward("r1", "family1", "Cinema", "", 30, null, 1L)
        rewardRepository.rewards.value = listOf(reward)
        rewardRepository.requests.value = listOf(RewardRequest("q1", "family1", "r1", child.id, "Cinema", 30, createdAt = 1L))
        val parentDashboard = parentViewModel()
        val childDashboard = childViewModel()
        parentDashboard.onAction(RewardAction.OpenEdit(reward))
        connectivityRepository.isServerReachable.value = false

        val blocked = listOf(
            parentDashboard to listOf(
                RewardAction.OpenAdd, RewardAction.OpenEdit(reward), RewardAction.OpenRemove(reward), RewardAction.SaveReward,
                RewardAction.ConfirmRemove, RewardAction.Approve("q1"), RewardAction.Decline("q1")
            ),
            childDashboard to listOf(StoreAction.AskForReward("r1"), StoreAction.CancelRequest("q1"))
        )
        blocked.forEach { (viewModel, actions) ->
            viewModel.events.test {
                actions.forEach {
                    viewModel.onAction(it)
                    assertThat(awaitItem()).isMessage(Res.string.connectivity_action_blocked)
                }
            }
        }
        assertThat(rewardRepository.calls).isEqualTo(emptyList<String>())
        parentDashboard.onAction(RewardAction.DismissDialog)
        assertThat(parentDashboard.success().role.rewardDialog).isEqualTo(RewardDialogState.Closed)
    }

    @Test
    fun `a reward notice pulls the rewards for a child too`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>()
        choreRepository.remoteChanges = remote
        childViewModel()
        val syncs = rewardRepository.syncCount

        remote.emit(RemoteChange.Rewards)

        assertThat(rewardRepository.syncCount).isEqualTo(syncs + 1)
    }

    @Test
    fun `a behavior notice pulls the list and leaves the ledger alone`() = runTest {
        val remote = MutableSharedFlow<RemoteChange>()
        choreRepository.remoteChanges = remote
        parentViewModel()
        val behaviorSyncs = behaviorRepository.syncCount
        val ledgerSyncs = transactionRepository.syncCount

        remote.emit(RemoteChange.Behaviors)

        assertThat(behaviorRepository.syncCount).isEqualTo(behaviorSyncs + 1)
        assertThat(transactionRepository.syncCount).isEqualTo(ledgerSyncs)
    }

    @Test
    fun `reading actions still work while disconnected`() = runTest {
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        viewModel.onAction(DashboardAction.ChangeTab(BehaviorRoute))

        assertThat(viewModel.success().shared.currentTab).isEqualTo(BehaviorRoute)
    }

    @Test
    fun `new chore draft picture stays allowed but existing chore pictures are paused`() {
        assertThat(DashboardAction.ShowChoreImageSourceDialog(NEW_CHORE_ID).changesServerData).isFalse()
        assertThat(DashboardAction.ShowChoreImageSourceDialog("c1").changesServerData).isTrue()
        assertThat(DashboardAction.ChangeTab(BehaviorRoute).changesServerData).isFalse()
        assertThat(DashboardAction.Refresh.changesServerData).isFalse()
        assertThat(DashboardAction.CreateChore.changesServerData).isTrue()
    }

    @Test
    fun `child request approval is rejected while disconnected`() = runTest {
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        val viewModel = childViewModel()
        connectivityRepository.isServerReachable.value = false

        viewModel.events.test {
            viewModel.onAction(DashboardAction.RequestApproval("c1"))
            assertThat(awaitItem()).isInstanceOf<DashboardEvent.ShowMessage>()
        }
        assertThat(choreRepository.chores.value.single().status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `photo proof captured after the server dropped closes the camera without uploading`() = runTest {
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        val viewModel = childViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = true))
        connectivityRepository.isServerReachable.value = false

        viewModel.events.test {
            viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1)))
            awaitItem()
        }
        val state = viewModel.success()
        assertThat(state.shared.showCameraCapture).isFalse()
        assertThat(state.role.photoProofChoreId).isNull()
        assertThat(choreRepository.chores.value.single().status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `reconnecting re-syncs chores and transactions and says back online`() = runTest {
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false
        val choreSyncs = choreRepository.syncCount
        val transactionSyncs = transactionRepository.syncCount
        val userLoads = authRepository.getCurrentUserCalls

        viewModel.events.test {
            connectivityRepository.isServerReachable.value = true
            assertThat(awaitItem()).isMessage(Res.string.connectivity_back_online)
        }
        assertThat(choreRepository.syncCount).isEqualTo(choreSyncs + 1)
        assertThat(transactionRepository.syncCount).isEqualTo(transactionSyncs + 1)
        // The user and members are reloaded: the dashboard may have opened from saved data.
        assertThat(authRepository.getCurrentUserCalls).isEqualTo(userLoads + 1)
        assertThat(viewModel.success().shared.canModify).isTrue()
        assertThat(viewModel.success().shared.isRefreshing).isFalse()
    }

    @Test
    fun `a refresh while disconnected keeps the banner - the change block and the last sync time`() = runTest {
        timeProvider.staticTime = 1_000_000L
        tokenStorage.lastSyncedAt.value = 900_000L
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        viewModel.onAction(DashboardAction.Refresh)

        val shared = viewModel.success().shared
        assertThat(shared.isDisconnected).isTrue()
        assertThat(shared.canModify).isFalse()
        assertThat(shared.lastSyncedLabel)
            .isEqualTo(formatSyncTime(900_000L, 1_000_000L, TimeZone.currentSystemDefault()))
    }

    @Test
    fun `a server drop while the dashboard is loading is shown once it has loaded`() = runTest {
        val gate = CompletableDeferred<Unit>()
        authRepository.currentUserGate = gate
        val viewModel = parentViewModel()
        assertThat(viewModel.state.value).isEqualTo(DashboardState.Loading)

        connectivityRepository.isServerReachable.value = false
        gate.complete(Unit)

        val shared = viewModel.success().shared
        assertThat(shared.isDisconnected).isTrue()
        assertThat(shared.canModify).isFalse()
    }

    @Test
    fun `opening with the server down shows the saved dashboard with the banner`() = runTest {
        connectivityRepository.isServerReachable.value = false
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))

        val viewModel = childViewModel()

        val shared = viewModel.success().shared
        assertThat(shared.isDisconnected).isTrue()
        assertThat(shared.chores.map { it.id }).isEqualTo(listOf("c1"))
    }

    @Test
    fun `a failed load is retried when the server comes back`() = runTest {
        connectivityRepository.isServerReachable.value = false
        authRepository.currentUserError = DataError.Network.NO_INTERNET
        val viewModel = parentViewModel()
        assertThat(viewModel.state.value).isInstanceOf<DashboardState.Error>()

        authRepository.currentUserError = null
        connectivityRepository.isServerReachable.value = true

        assertThat(viewModel.success().shared.isDisconnected).isFalse()
    }

    private fun signInViewOnly() {
        tokenStorage.isViewOnly.value = true
        connectivityRepository.isServerReachable.value = false
    }

    /** What the real repository does before it answers Renewed. */
    private fun renewed(): SessionRenewal {
        tokenStorage.isViewOnly.value = false
        return SessionRenewal.Renewed
    }

    @Test
    fun `a view-only dashboard shows saved data and sends nothing`() = runTest {
        signInViewOnly()
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))

        val viewModel = childViewModel()

        assertThat(viewModel.success().shared.chores.map { it.id }).isEqualTo(listOf("c1"))
        assertThat(viewModel.success().shared.isDisconnected).isTrue()
        assertThat(choreRepository.syncCount).isEqualTo(0)
        assertThat(authRepository.renewals).isEqualTo(0)
    }

    @Test
    fun `a reachable server alone does not unlock changes - nor a PIN change`() = runTest {
        signInViewOnly()
        authRepository.onRenew = { SessionRenewal.Postponed(DataError.Network.TOO_MANY_REQUESTS) }
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = true

        assertThat(viewModel.success().shared.canModify).isFalse()
        viewModel.events.test {
            viewModel.onAction(DashboardAction.ApproveChore("c1"))
            assertThat(awaitItem()).isMessage(Res.string.connectivity_action_blocked)
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)
            assertThat(awaitItem()).isMessage(Res.string.connectivity_action_blocked)
        }
        assertThat(authRepository.setupPinCalls).isEqualTo(emptyList())
        connectivityRepository.isServerReachable.value = false
    }

    @Test
    fun `the session is renewed before anything is synced and only then it says back online`() = runTest {
        signInViewOnly()
        val viewModel = parentViewModel()
        val gate = CompletableDeferred<Unit>()
        authRepository.onRenew = { gate.await(); renewed() }

        viewModel.events.test {
            connectivityRepository.isServerReachable.value = true
            expectNoEvents()
            assertThat(choreRepository.syncCount).isEqualTo(0)

            gate.complete(Unit)
            assertThat(awaitItem()).isMessage(Res.string.connectivity_back_online)
        }
        assertThat(choreRepository.syncCount > 0).isTrue()
        assertThat(viewModel.success().shared.canModify).isTrue()
        assertThat(authRepository.renewals).isEqualTo(1)
    }

    @Test
    fun `a dashboard opened view only with the server already back renews too`() = runTest {
        tokenStorage.isViewOnly.value = true
        authRepository.onRenew = { renewed() }

        val viewModel = childViewModel()

        assertThat(viewModel.success().shared.canModify).isTrue()
        assertThat(choreRepository.syncCount > 0).isTrue()
    }

    @Test
    fun `a refused sign-in leads back to Select Profile`() = runTest {
        signInViewOnly()
        val viewModel = parentViewModel()
        authRepository.onRenew = { SessionRenewal.SignInNeeded }

        viewModel.events.test {
            connectivityRepository.isServerReachable.value = true
            assertThat(awaitItem()).isEqualTo(DashboardEvent.SignInAgain("family1"))
        }
        assertThat(authRepository.renewals).isEqualTo(1)
    }

    @Test
    fun `a postponed renewal is tried again later and stops when the server is lost`() = runTest(testDispatcher) {
        signInViewOnly()
        val viewModel = parentViewModel()
        authRepository.onRenew = { SessionRenewal.Postponed(DataError.Network.TOO_MANY_REQUESTS) }
        connectivityRepository.isServerReachable.value = true
        assertThat(authRepository.renewals).isEqualTo(1)

        advanceTimeBy(31_000)
        assertThat(authRepository.renewals).isEqualTo(2)

        connectivityRepository.isServerReachable.value = false
        advanceTimeBy(120_000)
        assertThat(authRepository.renewals).isEqualTo(2)

        authRepository.onRenew = { renewed() }
        connectivityRepository.isServerReachable.value = true
        assertThat(viewModel.success().shared.canModify).isTrue()
    }

    @Test
    fun `retry on the error screen loads the dashboard again`() = runTest {
        authRepository.currentUserError = DataError.Network.NO_INTERNET
        val viewModel = parentViewModel()
        assertThat(viewModel.state.value).isInstanceOf<DashboardState.Error>()

        authRepository.currentUserError = null
        viewModel.onAction(DashboardAction.Refresh)

        assertThat(viewModel.success().shared.user).isEqualTo(parent)
    }

    @Test
    fun `retry checks the server health immediately`() = runTest {
        val viewModel = parentViewModel()
        connectivityRepository.isServerReachable.value = false

        viewModel.onAction(DashboardAction.RetryConnection)

        assertThat(connectivityRepository.healthChecks).isEqualTo(1)
    }

    @Test
    fun `last sync time is formatted for the banner`() = runTest {
        timeProvider.staticTime = 1_000_000L
        val viewModel = parentViewModel()

        tokenStorage.lastSyncedAt.value = 900_000L

        assertThat(viewModel.success().shared.lastSyncedLabel)
            .isEqualTo(formatSyncTime(900_000L, 1_000_000L, TimeZone.currentSystemDefault()))
    }

    @Test
    fun `loading the dashboard sends queued changes and pulls once`() = runTest {
        parentViewModel()

        assertThat(choreRepository.syncCount).isEqualTo(1)
        assertThat(transactionRepository.syncCount).isEqualTo(1)
    }

    @Test
    fun `loading in single device mode sends nothing`() = runTest {
        tokenStorage.isOfflineMode.value = true

        parentViewModel()

        assertThat(choreRepository.syncCount).isEqualTo(0)
        assertThat(transactionRepository.syncCount).isEqualTo(0)
    }

    @Test
    fun `a queued chore or points change the server refused is explained`() = runTest {
        val viewModel = childViewModel()

        viewModel.events.test {
            choreRepository.refused.emit(RefusedChange.ChoreCreate("family1", "Dishes"))
            assertThat(awaitItem()).isMessage(Res.string.sync_refused_chore_create)
            choreRepository.refused.emit(RefusedChange.ChorePicture("family1", "Dishes"))
            assertThat(awaitItem()).isMessage(Res.string.sync_refused_chore_picture)
            transactionRepository.refused.emit(RefusedChange.PointsEntry("family1", -5))
            assertThat(awaitItem()).isMessage(Res.string.sync_refused_points)
        }
    }

    @Test
    fun `a refused change of another family is not shown`() = runTest {
        val viewModel = parentViewModel()

        viewModel.events.test {
            choreRepository.refused.emit(RefusedChange.ChoreCreate("family2", "Dishes"))
            expectNoEvents()
        }
    }
}
