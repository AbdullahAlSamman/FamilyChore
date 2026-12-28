package org.aals.family.chore.feature.dashboard.presentation

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.reward_already_decided_error
import familychore.core.generated.resources.reward_ask_changed_error
import familychore.core.generated.resources.reward_request_failed_error
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.usecase.redemptionTransaction
import org.aals.family.chore.core.domain.validation.IdValidator
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.components.shownInStore
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChildStoreTest {

    private val auth = FakeAuthRepository()
    private val ledger = FakeTransactionRepository()
    private val rewards = FakeRewardRepository()
    private val chores = FakeChoreRepository()
    private val time = FakeTimeProvider(1000L)
    private val sara = User("child1", "family1", "Sara", UserRole.CHILD)
    private val cinema = Reward("r1", "family1", "Cinema", "", 30, null, 1L)
    private val zoo = Reward("r2", "family1", "Zoo", "", 40, null, 2L)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        auth.currentUser = sara
        auth.familyMembers = mutableListOf(User("parent1", "family1", "Mama", UserRole.PARENT), sara)
        ledger.transactions.value = listOf(Transaction("t1", "family1", "child1", "parent1", 50, TransactionType.BONUS, 1L, "Dishes"))
        rewards.rewards.value = listOf(cinema, zoo)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): ChildDashboardViewModel {
        val connectivity = FakeConnectivityRepository()
        val storage = FakeTokenStorage().apply {
            token.value = "session"
            userId.value = sara.id
        }
        val preferences = AppPreferencesRepositoryImpl(storage)
        return ChildDashboardViewModel(
            authRepository = auth,
            transactionRepository = ledger,
            choreRepository = chores,
            rewardRepository = rewards,
            observeConnectivityUseCase = ObserveConnectivityUseCase(storage, connectivity),
            connectivityRepository = connectivity,
            choreGenerationUseCase = ChoreGenerationUseCase(chores, preferences, time),
            appPreferences = preferences,
            hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(chores, ledger, FakeBehaviorRepository(), rewards, auth, storage),
            logger = Logger.withTag("ChildStoreTest"),
            timeProvider = time,
        )
    }

    private val ChildDashboardViewModel.success get() = state.value as DashboardState.Success<ChildRoleState>

    private fun request(id: String, status: RewardRequestStatus = RewardRequestStatus.OPEN, user: String = "child1", decidedAt: Long? = null) =
        RewardRequest(id, "family1", "r1", user, "Cinema", 30, null, status, 1L, null, decidedAt)

    @Test
    fun `an open request reserves its price until it is taken back`() = runTest {
        val viewModel = createViewModel()
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(50)

        viewModel.onAction(StoreAction.AskForReward("r1"))
        assertThat(IdValidator.validate(rewards.calls.single())).isNull()
        assertThat(viewModel.success.shared.user.points).isEqualTo(50)
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)

        viewModel.onAction(StoreAction.AskForReward("r2")) // 40 points, only 20 are left
        assertThat(rewards.calls.size).isEqualTo(1)

        viewModel.onAction(StoreAction.CancelRequest(rewards.requests.value.single().id))
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(50)
        viewModel.onAction(StoreAction.AskForReward("r2"))
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(10)
        assertThat(ledger.addedTransactions).isEmpty()
    }

    @Test
    fun `an approval elsewhere never changes what is left - whichever part arrives first`() = runTest {
        val approved = request("q1", RewardRequestStatus.APPROVED, decidedAt = 2L)
        val before = ledger.transactions.value
        val after = before + redemptionTransaction(approved, "parent1", 2L)
        rewards.requests.value = listOf(request("q1"))
        val viewModel = createViewModel()
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)

        rewards.requests.value = listOf(approved)
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)
        viewModel.onAction(StoreAction.AskForReward("r2")) // 40 points
        assertThat(rewards.calls).isEmpty()
        ledger.transactions.value = after
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)

        ledger.transactions.value = before
        rewards.requests.value = listOf(request("q1"))
        ledger.transactions.value = after
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)
        rewards.requests.value = listOf(approved)
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(20)
    }

    @Test
    fun `requests of siblings on this device neither show nor reserve`() = runTest {
        rewards.requests.value = listOf(request("q1", user = "child2"))

        val viewModel = createViewModel()

        assertThat(viewModel.success.shared.rewardRequests).isEmpty()
        assertThat(viewModel.success.shared.availablePoints).isEqualTo(50)
    }

    @Test
    fun `a double tap asks once and cancels once`() = runTest {
        val viewModel = createViewModel()
        rewards.gate = CompletableDeferred()
        repeat(2) { viewModel.onAction(StoreAction.AskForReward("r1")) }
        assertThat(viewModel.success.role.askingRewardId).isEqualTo("r1")
        rewards.gate?.complete(Unit)
        assertThat(rewards.calls.size).isEqualTo(1)
        assertThat(viewModel.success.role.askingRewardId).isNull()

        val id = rewards.calls.single()
        rewards.gate = CompletableDeferred()
        repeat(2) { viewModel.onAction(StoreAction.CancelRequest(id)) }
        rewards.gate?.complete(Unit)
        assertThat(rewards.calls).containsExactly(id, "CANCELLED $id child1")
        assertThat(viewModel.success.role.cancellingRequestIds).isEqualTo(emptySet())
    }

    @Test
    fun `asking again after a lost answer uses the same id and a new wish a new one`() = runTest {
        val viewModel = createViewModel()
        viewModel.events.test {
            rewards.requestError = RewardRequestError.FAILED
            viewModel.onAction(StoreAction.AskForReward("r1"))
            assertThat(awaitItem()).isMessage(Res.string.reward_request_failed_error)
        }
        rewards.requestError = null
        viewModel.onAction(StoreAction.AskForReward("r1"))
        assertThat(rewards.calls[1]).isEqualTo(rewards.calls[0])

        rewards.requests.value = emptyList()
        viewModel.onAction(StoreAction.AskForReward("r1"))
        assertThat(rewards.calls[2]).isNotEqualTo(rewards.calls[0])
    }

    @Test
    fun `a refusal says why and brings the store up to date`() = runTest {
        rewards.requests.value = listOf(request("q1"))
        ledger.transactions.value = ledger.transactions.value.map { it.copy(amount = 90) }
        val viewModel = createViewModel()
        val syncs = rewards.syncCount
        viewModel.events.test {
            rewards.requestError = RewardRequestError.REWARD_CHANGED
            viewModel.onAction(StoreAction.AskForReward("r1"))
            assertThat(awaitItem()).isMessage(Res.string.reward_ask_changed_error)
            rewards.requestError = RewardRequestError.ALREADY_DECIDED
            viewModel.onAction(StoreAction.CancelRequest("q1"))
            assertThat(awaitItem()).isMessage(Res.string.reward_already_decided_error)
        }
        assertThat(rewards.syncCount).isEqualTo(syncs + 2)
    }

    @Test
    fun `the store lists open requests then the latest five decisions`() {
        val decided = (1..7).map { request("d$it", if (it % 2 == 0) RewardRequestStatus.APPROVED else RewardRequestStatus.DECLINED, decidedAt = it.toLong()) }
        val cancelled = request("c", RewardRequestStatus.CANCELLED, decidedAt = 9L)

        assertThat((decided + cancelled + request("open")).shownInStore().map { it.id }).containsExactly("open", "d7", "d6", "d5", "d4", "d3")
    }
}
