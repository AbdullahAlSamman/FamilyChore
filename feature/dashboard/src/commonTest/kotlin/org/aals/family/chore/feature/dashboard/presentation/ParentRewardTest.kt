package org.aals.family.chore.feature.dashboard.presentation

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.reward_already_decided_error
import familychore.core.generated.resources.reward_changed_error
import familychore.core.generated.resources.reward_gone_error
import familychore.core.generated.resources.reward_not_enough_points_error
import familychore.core.generated.resources.reward_point_cost_too_high_error
import familychore.core.generated.resources.reward_remove_failed_error
import familychore.core.generated.resources.reward_request_failed_error
import familychore.core.generated.resources.reward_save_failed_error
import familychore.core.generated.resources.reward_title_empty_error
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.usecase.redemptionTransaction
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.validation.IdValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.jetbrains.compose.resources.StringResource
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParentRewardTest {

    private val auth = FakeAuthRepository()
    private val ledger = FakeTransactionRepository()
    private val rewards = FakeRewardRepository()
    private val behaviors = FakeBehaviorRepository()
    private val chores = FakeChoreRepository()
    private val time = FakeTimeProvider(1000L)
    private val parent = User("parent1", "family1", "Mama", UserRole.PARENT)
    private val sara = User("child1", "family1", "Sara", UserRole.CHILD)
    private val cinema = Reward("r1", "family1", "Cinema", "On Friday", 30, "bundled:clean", 1L)
    private val request = RewardRequest("q1", "family1", "r1", "child1", "Cinema", 30, createdAt = 1L)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        auth.currentUser = parent
        auth.familyMembers = mutableListOf(parent, sara)
        rewards.rewards.value = listOf(cinema)
        rewards.requests.value = listOf(request)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): ParentDashboardViewModel {
        val connectivity = FakeConnectivityRepository()
        val storage = FakeTokenStorage().apply {
            token.value = "session"
            userId.value = parent.id
        }
        val preferences = AppPreferencesRepositoryImpl(storage)
        return ParentDashboardViewModel(
            authRepository = auth,
            transactionRepository = ledger,
            choreRepository = chores,
            rewardRepository = rewards,
            observeConnectivityUseCase = ObserveConnectivityUseCase(storage, connectivity),
            connectivityRepository = connectivity,
            choreGenerationUseCase = ChoreGenerationUseCase(chores, preferences, time),
            appPreferences = preferences,
            profilePictureRepository = FakeProfilePictureRepository(),
            behaviorRepository = behaviors,
            hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(chores, ledger, behaviors, rewards, auth, storage),
            logger = Logger.withTag("ParentRewardTest"),
            timeProvider = time,
        )
    }

    private val ParentDashboardViewModel.success get() = state.value as DashboardState.Success<ParentRoleState>
    private val ParentDashboardViewModel.form get() = success.role.rewardDialog as RewardDialogState.Edit
    private fun UiText?.id(): StringResource? = (this as? UiText.StringResource)?.id

    @Test
    fun `a new reward is saved with trimmed values and its picture`() = runTest {
        rewards.rewards.value = emptyList()
        val viewModel = createViewModel()

        viewModel.onAction(RewardAction.OpenAdd)
        viewModel.onAction(RewardAction.OnTitleChange(" Zoo "))
        viewModel.onAction(RewardAction.OnDescriptionChange(" With grandma "))
        viewModel.onAction(RewardAction.OnPointCostChange("120"))
        viewModel.onAction(RewardAction.OpenPicturePicker)
        assertThat(viewModel.form.isChoosingPicture).isTrue()
        viewModel.onAction(RewardAction.SelectPicture("dishes"))
        assertThat(viewModel.form.isChoosingPicture).isFalse()
        val id = viewModel.form.id
        viewModel.onAction(RewardAction.SaveReward)

        assertThat(IdValidator.validate(id)).isNull()
        assertThat(viewModel.success.shared.rewards)
            .containsExactly(Reward(id, "family1", "Zoo", "With grandma", 120, "bundled:dishes", 1000L))
        assertThat(viewModel.success.role.rewardDialog).isEqualTo(RewardDialogState.Closed)
    }

    @Test
    fun `invalid values show their errors and save nothing`() = runTest {
        rewards.rewards.value = emptyList()
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenAdd)
        assertThat(viewModel.form.titleError).isNull() // an untouched form accuses nobody

        viewModel.onAction(RewardAction.OnPointCostChange("10001"))
        assertThat(viewModel.form.pointCostError.id()).isEqualTo(Res.string.reward_point_cost_too_high_error)
        viewModel.onAction(RewardAction.SaveReward)

        assertThat(viewModel.form.titleError.id()).isEqualTo(Res.string.reward_title_empty_error)
        assertThat(viewModel.form.isSaving).isFalse()
        assertThat(rewards.rewards.value).isEmpty()
    }

    @Test
    fun `an edit keeps the age of the reward and can remove its picture`() = runTest {
        val viewModel = createViewModel()

        viewModel.onAction(RewardAction.OpenEdit(cinema))
        assertThat(viewModel.form.title).isEqualTo("Cinema")
        viewModel.onAction(RewardAction.OnPointCostChange("45"))
        viewModel.onAction(RewardAction.SelectPicture(null))
        viewModel.onAction(RewardAction.SaveReward)

        assertThat(rewards.rewards.value).containsExactly(cinema.copy(pointCost = 45, iconName = null))
    }

    @Test
    fun `an edit over another parent's change shows it and keeps what was typed`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenEdit(cinema))
        viewModel.onAction(RewardAction.OnPointCostChange("45"))
        rewards.rewards.value = listOf(cinema.copy(title = "Big cinema", pointCost = 60))

        viewModel.onAction(RewardAction.SaveReward)

        assertThat(viewModel.form.saveError.id()).isEqualTo(Res.string.reward_changed_error)
        assertThat(viewModel.form.title).isEqualTo("Big cinema")
        assertThat(viewModel.form.pointCost).isEqualTo("45")

        viewModel.onAction(RewardAction.SaveReward)
        assertThat(rewards.rewards.value).containsExactly(cinema.copy(title = "Big cinema", pointCost = 45))
    }

    @Test
    fun `a new reward another parent changed after a lost answer is overwritten only by a second save`() = runTest {
        rewards.rewards.value = emptyList()
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenAdd)
        viewModel.onAction(RewardAction.OnTitleChange("Cinema"))
        viewModel.onAction(RewardAction.OnPointCostChange("50"))
        rewards.error = DataError.Network.REQUEST_TIMEOUT
        viewModel.onAction(RewardAction.SaveReward)
        rewards.error = null
        val dearer = Reward(viewModel.form.id, "family1", "Cinema", "", 80, null, 1000L)
        rewards.rewards.value = listOf(dearer)

        viewModel.onAction(RewardAction.SaveReward)
        assertThat(viewModel.form.saveError.id()).isEqualTo(Res.string.reward_changed_error)
        assertThat(viewModel.form.pointCost).isEqualTo("50")
        assertThat(rewards.rewards.value).containsExactly(dearer)

        viewModel.onAction(RewardAction.SaveReward)
        assertThat(rewards.rewards.value).containsExactly(dearer.copy(pointCost = 50))
        assertThat(viewModel.success.role.rewardDialog).isEqualTo(RewardDialogState.Closed)
    }

    @Test
    fun `failed saves keep the form open with the reason`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenEdit(cinema))

        rewards.error = DataError.Network.NO_INTERNET
        viewModel.onAction(RewardAction.SaveReward)
        assertThat(viewModel.form.saveError.id()).isEqualTo(Res.string.reward_save_failed_error)
        assertThat(viewModel.form.isSaving).isFalse()

        rewards.error = DataError.Network.NOT_FOUND
        val syncs = rewards.syncCount
        viewModel.onAction(RewardAction.SaveReward)
        assertThat(viewModel.form.saveError.id()).isEqualTo(Res.string.reward_gone_error)
        assertThat(rewards.syncCount).isEqualTo(syncs + 1)
    }

    @Test
    fun `a reward is removed after the confirmation`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenRemove(cinema))
        assertThat(rewards.rewards.value).containsExactly(cinema)

        rewards.error = DataError.Network.NO_INTERNET
        viewModel.onAction(RewardAction.ConfirmRemove)
        val dialog = viewModel.success.role.rewardDialog as RewardDialogState.Remove
        assertThat(dialog.saveError.id()).isEqualTo(Res.string.reward_remove_failed_error)

        rewards.error = null
        viewModel.onAction(RewardAction.ConfirmRemove)
        assertThat(rewards.rewards.value).isEmpty()
        assertThat(viewModel.success.role.rewardDialog).isEqualTo(RewardDialogState.Closed)
        // The request of the removed reward can still be decided.
        assertThat(viewModel.success.shared.rewardRequests).containsExactly(request)
    }

    @Test
    fun `a double tap decides once and names the parent`() = runTest {
        val viewModel = createViewModel()
        rewards.gate = CompletableDeferred()

        viewModel.onAction(RewardAction.Approve("q1"))
        viewModel.onAction(RewardAction.Approve("q1"))
        viewModel.onAction(RewardAction.Decline("q1"))
        assertThat(viewModel.success.role.decidingRequestIds).isEqualTo(setOf("q1"))
        rewards.gate?.complete(Unit)

        assertThat(rewards.calls).containsExactly("APPROVED q1 parent1")
        assertThat(viewModel.success.role.decidingRequestIds).isEqualTo(emptySet())
        // The repository writes the ledger entry, together with the decision.
        assertThat(ledger.addedTransactions).isEmpty()
    }

    @Test
    fun `a request another parent approved is gone as soon as its points are taken`() = runTest {
        val bonus = Transaction("t1", "family1", "child1", "parent1", 50, TransactionType.BONUS, 1L, "Dishes")
        val later = request.copy(id = "q2", createdAt = 2L)
        rewards.requests.value = listOf(later, request)
        ledger.transactions.value = listOf(bonus)
        val viewModel = createViewModel()
        assertThat(viewModel.success.shared.undecidedRequests).containsExactly(request, later)

        ledger.transactions.value = listOf(bonus, redemptionTransaction(request, "parent2", 3L))
        assertThat(viewModel.success.shared.undecidedRequests).containsExactly(later)

        rewards.requests.value = listOf(later, request.copy(status = RewardRequestStatus.APPROVED))
        assertThat(viewModel.success.shared.undecidedRequests).containsExactly(later)
    }

    @Test
    fun `a refused decision says why and brings the data up to date`() = runTest {
        val viewModel = createViewModel()
        val expected = mapOf(
            RewardRequestError.NOT_ENOUGH_POINTS to Res.string.reward_not_enough_points_error,
            RewardRequestError.ALREADY_DECIDED to Res.string.reward_already_decided_error,
        )
        viewModel.events.test {
            expected.forEach { (error, message) ->
                val syncs = ledger.syncCount
                rewards.requestError = error
                viewModel.onAction(RewardAction.Approve("q1"))
                assertThat(awaitItem()).isMessage(message)
                assertThat(ledger.syncCount).isEqualTo(syncs + 1)
            }
            rewards.requestError = RewardRequestError.FAILED
            viewModel.onAction(RewardAction.Decline("q1"))
            assertThat(awaitItem()).isMessage(Res.string.reward_request_failed_error)
        }
        assertThat(viewModel.success.role.decidingRequestIds).isEqualTo(emptySet())
    }

    @Test
    fun `an open form survives a refresh`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(RewardAction.OpenEdit(cinema))
        viewModel.onAction(RewardAction.OnTitleChange("Zoo"))

        viewModel.onAction(DashboardAction.Refresh)

        assertThat(viewModel.success.role.rewardDialog).isInstanceOf(RewardDialogState.Edit::class)
        assertThat(viewModel.form.title).isEqualTo("Zoo")
        assertThat(viewModel.success.shared.rewards).isNotNull().containsExactly(cinema)
    }

    @Test
    fun `rewards get a try of their own when the full sync stops before them`() = runTest {
        rewards.listStatus.value = ListStatus.NOT_LOADED
        chores.syncError = DataError.Network.SERVER_ERROR
        rewards.syncError = DataError.Network.SERVER_ERROR
        val viewModel = createViewModel()
        assertThat(rewards.syncCount).isEqualTo(1)
        assertThat(viewModel.success.shared.rewardListStatus).isEqualTo(ListStatus.FAILED)

        rewards.syncError = null
        viewModel.onAction(DashboardAction.ReloadRewards)
        assertThat(viewModel.success.shared.rewardListStatus).isEqualTo(ListStatus.LOADED)
    }
}
