package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTasksRoute
import org.aals.family.chore.core.domain.util.parseDateToEpochMillis
import familychore.core.generated.resources.chore_active_days_missing_error
import familychore.core.generated.resources.chore_points_too_high_error
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.chore_create_failed
import familychore.core.generated.resources.chore_image_update_failed
import familychore.core.generated.resources.chore_update_failed
import familychore.core.generated.resources.chore_update_not_on_server
import familychore.core.generated.resources.day_monday
import familychore.core.generated.resources.day_sunday
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.containsExactly
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.HardwareAvailabilityRepository
import org.aals.family.chore.core.domain.repository.ProfilePictureRepository
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.validation.IdValidator
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.dashboard.presentation.components.weekdayChips
import org.aals.family.chore.feature.dashboard.presentation.navigation.BehaviorRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTodayRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.HistoryRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentOverviewRoute
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

@OptIn(ExperimentalCoroutinesApi::class)
class ParentDashboardViewModelTest {

    private val rewardRepository = FakeRewardRepository()

    private lateinit var viewModel: ParentDashboardViewModel
    private lateinit var authRepository: FakeAuthRepository
    private lateinit var transactionRepository: FakeTransactionRepository
    private lateinit var choreRepository: FakeChoreRepository
    private lateinit var connectivityRepository: FakeConnectivityRepository
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var observeConnectivityUseCase: ObserveConnectivityUseCase
    private lateinit var timeProvider: FakeTimeProvider
    private lateinit var profilePictureRepository: FakeProfilePictureRepository
    private lateinit var hardwareAvailabilityRepository: FakeHardwareAvailabilityRepository
    private val testDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        transactionRepository = FakeTransactionRepository()
        choreRepository = FakeChoreRepository()
        connectivityRepository = FakeConnectivityRepository()
        tokenStorage = FakeTokenStorage()
        observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository)
        timeProvider = FakeTimeProvider(virtualTime = { testDispatcher.scheduler.currentTime })
        profilePictureRepository = FakeProfilePictureRepository()
        hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository()
        
        // Default mock setup
        authRepository.currentUser = User("parent1", "family1", "Parent", UserRole.PARENT)
        authRepository.familyMembers = mutableListOf(
            User("child1", "family1", "Alice", UserRole.CHILD, 100),
            User("child2", "family1", "Bob", UserRole.CHILD, 50)
        )
        
        viewModel = ParentDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = observeConnectivityUseCase,
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            profilePictureRepository = profilePictureRepository,
            behaviorRepository = FakeBehaviorRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, FakeBehaviorRepository(), rewardRepository, authRepository, tokenStorage),
            hardwareAvailabilityRepository = hardwareAvailabilityRepository,
            logger = Logger.withTag("DashboardViewModelTest"),
            timeProvider = timeProvider
        )
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is Success for parent`() = runTest {
        viewModel.state.test {
            val state = awaitItem()
            assertThat(state is DashboardState.Success).isEqualTo(expected = true)
            val successState = state as DashboardState.Success<ParentRoleState>
            assertThat(successState.shared.user.role).isEqualTo(UserRole.PARENT)
            assertThat(successState.shared.currentTab).isEqualTo(ParentOverviewRoute)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `initial state loads family members`() = runTest {
        viewModel.state.test {
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.shared.familyMembers.size).isEqualTo(2)
            assertThat(state.shared.familyMembers[0].nickname).isEqualTo("Alice")
            assertThat(state.role.selectedAssigneeId).isEqualTo("child1")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ChangeTab action updates state`() = runTest {
        viewModel.state.test {
            awaitItem() // Skip initial state
            viewModel.onAction(DashboardAction.ChangeTab(BehaviorRoute))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.shared.currentTab).isEqualTo(BehaviorRoute)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Load dashboard computes pendingCounts correctly for parent`() = runTest {
        val now = 1000L
        timeProvider.staticTime = now
        val parentPendingChore = Chore(
            id = "chore_child1_1", familyId = "family1", name = "Test 1", description = null, points = 10,
            status = ChoreStatus.PENDING_APPROVAL, assignedTo = "child1", createdBy = "parent1", createdAt = now, updatedAt = now
        )
        val childPendingChore = Chore(
            id = "chore_child2_1", familyId = "family1", name = "Test 2", description = null, points = 10,
            status = ChoreStatus.PENDING, assignedTo = "child2", createdBy = "parent1", createdAt = now, updatedAt = now
        )
        choreRepository.chores.value = listOf(parentPendingChore, childPendingChore)

        // Test as PARENT
        viewModel.onAction(DashboardAction.Refresh)
        viewModel.state.test {
            val state = awaitItem()
            if (state is DashboardState.Success) {
                assertThat(state.shared.pendingCounts["tasks"]).isEqualTo(1)
                assertThat(state.shared.pendingCounts["child1"]).isEqualTo(1)
                assertThat(state.shared.pendingCounts["child2"] == null).isEqualTo(true)
            } else {
                val nextState = awaitItem() as DashboardState.Success<ParentRoleState>
                assertThat(nextState.shared.pendingCounts["tasks"]).isEqualTo(1)
                assertThat(nextState.shared.pendingCounts["child1"]).isEqualTo(1)
                assertThat(nextState.shared.pendingCounts["child2"] == null).isEqualTo(true)
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun dailyTemplate(now: Long) = Chore(
        id = "template1", familyId = "family1", name = "Daily Chore", description = null, points = 10,
        status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1", createdAt = now, updatedAt = now,
        recurrence = org.aals.family.chore.core.domain.model.Recurrence.DAILY
    )

    @Test
    fun `Load dashboard in single-device mode creates daily instances`() = runTest {
        timeProvider.staticTime = 1000L
        tokenStorage.setOfflineMode(true)
        choreRepository.chores.value = listOf(dailyTemplate(1000L))

        viewModel.onAction(DashboardAction.Refresh)
        viewModel.state.test {
            var state = awaitItem()
            while (state !is DashboardState.Success || !state.shared.isOfflineMode) {
                state = awaitItem()
            }
            // Wait for coroutines to settle and generation to finish
            kotlinx.coroutines.delay(50)

            assertThat(choreRepository.createdChores.isNotEmpty()).isEqualTo(true)
            assertThat(choreRepository.createdChores.first().parentChoreId).isEqualTo("template1")

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Load dashboard with a server leaves daily instances to the server job`() = runTest {
        timeProvider.staticTime = 1000L
        tokenStorage.setOfflineMode(false)
        choreRepository.chores.value = listOf(dailyTemplate(1000L))

        viewModel.onAction(DashboardAction.Refresh)
        viewModel.state.test {
            var state = awaitItem()
            while (state !is DashboardState.Success) {
                state = awaitItem()
            }
            kotlinx.coroutines.delay(50)

            assertThat(choreRepository.createdChores.isEmpty()).isEqualTo(true)

            cancelAndIgnoreRemainingEvents()
        }
    }

    /** New ids are random UUIDs that fit the server `varchar(50)` id columns (T43). */
    private fun assertIsServerSafeUuid(id: String) {
        assertThat(IdValidator.validate(id)).isNull()
        assertThat(UUID_PATTERN.matches(id)).isTrue()
    }

    @Test
    fun `ApproveChore adds transaction and updates member points`() = runTest {
        val now = 1000L
        timeProvider.staticTime = now
        val pendingChore = Chore(
            id = "chore_child1_1", familyId = "family1", name = "Clean Room", description = null, points = 20,
            status = ChoreStatus.PENDING_APPROVAL, assignedTo = "child1", createdBy = "parent1", createdAt = now, updatedAt = now
        )
        choreRepository.chores.value = listOf(pendingChore)

        viewModel.onAction(DashboardAction.Refresh)
        viewModel.state.test {
            awaitItem() // Skip initial state
            
            viewModel.onAction(DashboardAction.ApproveChore("chore_child1_1"))
            
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            val child1 = state.shared.familyMembers.find { it.id == "child1" }
            assertThat(child1?.points).isEqualTo(20)
            val bonus = transactionRepository.addedTransactions.single()
            // The same entry the server records with the approval, held until it confirms that.
            assertThat(bonus).isEqualTo(
                Transaction(
                    "chore_child1_1", "family1", "child1", "parent1", 20, TransactionType.BONUS, now, "Clean Room"
                )
            )
            assertThat(transactionRepository.awaitedStatuses[bonus.id])
                .isEqualTo(ChoreStatusConfirmation("chore_child1_1", ChoreStatus.APPROVED))

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `points of a decision show before the sync that may wait for pictures`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 19)
        val approved = pendingApprovalChore()
        val rejected = windowChore(ChoreStatus.PENDING_APPROVAL)
        choreRepository.chores.value = listOf(approved, rejected)
        viewModel.onAction(DashboardAction.Refresh)
        choreRepository.onSync = { awaitCancellation() }

        viewModel.onAction(DashboardAction.ApproveChore(approved.id))
        viewModel.onAction(DashboardAction.DeclineChore(rejected.id))

        assertThat(transactionRepository.addedTransactions.map { it.amount }).isEqualTo(listOf(20, -5))
    }

    private fun pendingApprovalChore() = Chore(
        id = randomUUID(), familyId = "family1", name = "Clean Room", description = null, points = 20,
        status = ChoreStatus.PENDING_APPROVAL, assignedTo = "child1", createdBy = "parent1", createdAt = 1000L, updatedAt = 1000L
    )

    @Test
    fun `ApproveChore the server never received shows the not-on-server message and awards no points`() = runTest {
        val chore = pendingApprovalChore()
        choreRepository.chores.value = listOf(chore)
        choreRepository.updateStatusError = DataError.Network.NOT_FOUND
        viewModel.onAction(DashboardAction.Refresh)

        viewModel.events.test {
            viewModel.onAction(DashboardAction.ApproveChore(chore.id))

            assertThat(awaitItem()).isMessage(Res.string.chore_update_not_on_server)
        }
        assertThat(transactionRepository.addedTransactions.isEmpty()).isTrue()
    }

    @Test
    fun `DeclineChore after the active window rejects and holds the penalty until the rejection is confirmed`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 19)
        val chore = windowChore(ChoreStatus.PENDING_APPROVAL)
        choreRepository.chores.value = listOf(chore)
        viewModel.onAction(DashboardAction.Refresh)

        viewModel.onAction(DashboardAction.DeclineChore(chore.id))

        val penalty = transactionRepository.addedTransactions.single()
        assertThat(penalty.amount).isEqualTo(-5)
        assertThat(penalty.id).isEqualTo(chore.id)
        assertThat(penalty.userId).isEqualTo("child1")
        assertThat(transactionRepository.awaitedStatuses[penalty.id])
            .isEqualTo(ChoreStatusConfirmation(chore.id, ChoreStatus.REJECTED))
    }

    /** Due on Monday 2026-12-21 from 17:00 to 18:00, 5 points penalty. */
    private fun windowChore(status: ChoreStatus) = pendingApprovalChore().copy(
        status = status, recurrence = Recurrence.CUSTOM, penalty = 5,
        activeWindowStart = 17 * 60, activeWindowEnd = 18 * 60, dueDate = at("2026-12-21", 0)
    )

    private fun at(date: String, hour: Int): Long = parseDateToEpochMillis(date)!! + hour * 3_600_000L

    private fun status(id: String) = choreRepository.chores.value.single { it.id == id }.status

    @Test
    fun `DeclineChore takes the penalty once the window is over whatever the time of day`() = runTest {
        val decidedAt = mapOf(
            at("2026-12-21", 17) to ChoreStatus.PENDING,
            at("2026-12-21", 19) to ChoreStatus.REJECTED,
            at("2026-12-22", 9) to ChoreStatus.REJECTED,
            at("2026-12-22", 17) to ChoreStatus.REJECTED,
        )
        val dated = windowChore(ChoreStatus.PENDING_APPROVAL)
        val undated = dated.copy(id = "undated", dueDate = null, createdAt = at("2026-12-21", 12))
        for ((now, expected) in decidedAt) for (chore in listOf(dated, undated)) {
            transactionRepository.addedTransactions.clear()
            timeProvider.staticTime = now
            choreRepository.chores.value = listOf(chore)

            viewModel.onAction(DashboardAction.DeclineChore(chore.id))

            assertThat(status(chore.id)).isEqualTo(expected)
            val points = transactionRepository.addedTransactions.map { it.amount }
            assertThat(points).isEqualTo(if (expected == ChoreStatus.REJECTED) listOf(-5) else emptyList())
        }
    }

    private fun missedIds() = (viewModel.state.value as DashboardState.Success<ParentRoleState>).role.missedChoreIds

    @Test
    fun `a chore nobody submitted shows as missed once its window is over`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 17)
        val open = windowChore(ChoreStatus.PENDING)
        choreRepository.chores.value = listOf(open, windowChore(ChoreStatus.PENDING_APPROVAL))
        assertThat(missedIds()).isEqualTo(emptySet())

        timeProvider.staticTime = at("2026-12-21", 19)
        viewModel.onAction(DashboardAction.ChangeTab(ParentTasksRoute)) // no chore changed, only the time

        assertThat(missedIds()).isEqualTo(setOf(open.id))
    }

    private fun passMinutes(minutes: Int) {
        testDispatcher.scheduler.advanceTimeBy(minutes * 60_000L)
        testDispatcher.scheduler.runCurrent()
    }

    @Test
    fun `missed chores appear by themselves when their windows end`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 17)
        val first = windowChore(ChoreStatus.PENDING)
        val second = first.copy(id = "second", activeWindowEnd = 18 * 60 + 30)
        choreRepository.chores.value = listOf(first, second)

        passMinutes(60) // 18.00, the end minute still counts
        assertThat(missedIds()).isEqualTo(emptySet())
        passMinutes(1)
        assertThat(missedIds()).isEqualTo(setOf(first.id))
        passMinutes(30)
        assertThat(missedIds()).isEqualTo(setOf(first.id, second.id))
    }

    @Test
    fun `a chore submitted before its window ends never appears as missed`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 17)
        val chore = windowChore(ChoreStatus.PENDING)
        choreRepository.chores.value = listOf(chore)
        passMinutes(10)

        choreRepository.chores.value = listOf(chore.copy(status = ChoreStatus.PENDING_APPROVAL))
        passMinutes(60)

        assertThat(missedIds()).isEqualTo(emptySet())
    }

    @Test
    fun `a missed chore appears within a minute after the phone slept past the window`() = runTest {
        timeProvider.staticTime = at("2026-12-21", 9)
        val chore = windowChore(ChoreStatus.PENDING)
        choreRepository.chores.value = listOf(chore)

        timeProvider.staticTime = at("2026-12-21", 20) // the clock went on, waiting coroutines did not
        passMinutes(1)

        assertThat(missedIds()).isEqualTo(setOf(chore.id))
    }

    @Test
    fun `ApplyPenalty rejects a missed chore and takes its penalty`() = runTest {
        timeProvider.staticTime = at("2026-12-22", 9)
        val chore = windowChore(ChoreStatus.PENDING)
        choreRepository.chores.value = listOf(chore)

        viewModel.onAction(DashboardAction.ApplyPenalty(chore.id))

        assertThat(status(chore.id)).isEqualTo(ChoreStatus.REJECTED)
        assertThat(transactionRepository.addedTransactions.map { it.amount }).isEqualTo(listOf(-5))
        assertThat(missedIds()).isEqualTo(emptySet())
    }

    @Test
    fun `ExcuseChore closes a missed chore without points`() = runTest {
        timeProvider.staticTime = at("2026-12-22", 9)
        val chore = windowChore(ChoreStatus.PENDING)
        choreRepository.chores.value = listOf(chore)

        viewModel.onAction(DashboardAction.ExcuseChore(chore.id))

        assertThat(status(chore.id)).isEqualTo(ChoreStatus.EXCUSED)
        assertThat(transactionRepository.addedTransactions.isEmpty()).isTrue()
        assertThat(missedIds()).isEqualTo(emptySet())
    }

    @Test
    fun `a chore submitted in the meantime takes neither a penalty nor an excuse`() = runTest {
        timeProvider.staticTime = at("2026-12-22", 9)
        val chore = windowChore(ChoreStatus.PENDING_APPROVAL)
        choreRepository.chores.value = listOf(chore)

        viewModel.onAction(DashboardAction.ApplyPenalty(chore.id))
        viewModel.onAction(DashboardAction.ExcuseChore(chore.id))

        assertThat(status(chore.id)).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(transactionRepository.addedTransactions.isEmpty()).isTrue()
    }

    @Test
    fun `DeclineChore failing on the server shows the update failed message`() = runTest {
        val chore = pendingApprovalChore()
        choreRepository.chores.value = listOf(chore)
        choreRepository.updateStatusError = DataError.Network.CONFLICT
        viewModel.onAction(DashboardAction.Refresh)

        viewModel.events.test {
            viewModel.onAction(DashboardAction.DeclineChore(chore.id))

            assertThat(awaitItem()).isMessage(Res.string.chore_update_failed)
        }
        assertThat(transactionRepository.addedTransactions.isEmpty()).isTrue()
    }

    @Test
    fun `a refused preset or removal shows a message`() = runTest {
        val chore = pendingApprovalChore()
        choreRepository.chores.value = listOf(chore)
        choreRepository.savePresetError = DataError.Network.NOT_FOUND
        viewModel.onAction(DashboardAction.Refresh)

        viewModel.events.test {
            viewModel.onAction(DashboardAction.SelectChorePreset(chore.id, "bundled:laundry"))
            assertThat(awaitItem()).isMessage(Res.string.chore_image_update_failed)
            viewModel.onAction(DashboardAction.ClearChoreImage(chore.id))
            assertThat(awaitItem()).isMessage(Res.string.chore_image_update_failed)
        }
    }

    @Test
    fun `a custom picture is attached after the create - never sent as a temp path`() = runTest {
        viewModel.onAction(DashboardAction.OpenAddChore)
        viewModel.onAction(DashboardAction.OnChoreImagePicked(NEW_CHORE_ID, byteArrayOf(1, 2, 3)))
        viewModel.onAction(DashboardAction.OnChoreNameChange("Wash Dishes"))
        viewModel.onAction(DashboardAction.CreateChore)

        val created = choreRepository.createdChores.single()
        assertThat(created.iconName).isNull()
        assertThat(choreRepository.savedImagePaths).containsExactly(created.id to "/temp/fake_chore.jpg")
        assertThat(choreRepository.clearedTempImages.isEmpty()).isTrue() // the attach still needs the file
    }

    private fun parentRole() = (viewModel.state.value as DashboardState.Success<ParentRoleState>).role

    private fun openAddChore() = parentRole().addChore as AddChoreState.Open

    /** Opens the Add Chore form and types a name and points. */
    private fun fillAddChore(name: String = "Wash Dishes", points: String = "20") {
        viewModel.onAction(DashboardAction.OpenAddChore)
        viewModel.onAction(DashboardAction.OnChoreNameChange(name))
        viewModel.onAction(DashboardAction.OnChorePointsChange(points))
    }

    @Test
    fun `CreateChore saves the form and closes it`() = runTest {
        fillAddChore(name = " Wash Dishes ", points = "20")
        viewModel.onAction(DashboardAction.SelectAssignee("child2"))
        viewModel.onAction(DashboardAction.OnChoreRequiresPhotoProofToggle(true))

        viewModel.onAction(DashboardAction.CreateChore)

        val created = choreRepository.createdChores.single()
        assertThat(created.name).isEqualTo("Wash Dishes")
        assertThat(created.points).isEqualTo(20)
        assertThat(created.assignedTo).isEqualTo("child2")
        assertThat(created.requiresPhotoProof).isTrue()
        assertIsServerSafeUuid(created.id)
        assertThat(parentRole().addChore).isEqualTo(AddChoreState.Closed)
        val shared = (viewModel.state.value as DashboardState.Success<ParentRoleState>).shared
        assertThat(shared.chores.any { it.name == "Wash Dishes" }).isTrue()
    }

    @Test
    fun `the form is empty when it is opened again after a save`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)

        viewModel.onAction(DashboardAction.OpenAddChore)

        assertThat(openAddChore()).isEqualTo(AddChoreState.Open())
    }

    @Test
    fun `an invalid name keeps the form open with what was typed`() = runTest {
        listOf("", "123", "a!b", "Helping others").forEach { name ->
            fillAddChore(name = name)
            viewModel.onAction(DashboardAction.CreateChore)

            assertThat(openAddChore().form.nameError != null).isTrue()
            assertThat(openAddChore().form.name).isEqualTo(name)
            assertThat(openAddChore().form.points).isEqualTo("20")
        }
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
    }

    @Test
    fun `invalid points keep the form open with what was typed`() = runTest {
        listOf("0", "", "1001", "-1", "ten").forEach { points ->
            fillAddChore(points = points)
            viewModel.onAction(DashboardAction.CreateChore)

            assertThat(openAddChore().form.pointsError != null).isTrue()
            assertThat(openAddChore().form.points).isEqualTo(points)
            assertThat(openAddChore().form.name).isEqualTo("Wash Dishes")
        }
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
    }

    @Test
    fun `typing clears the error of that field`() = runTest {
        fillAddChore(name = "", points = "0")
        viewModel.onAction(DashboardAction.CreateChore)

        viewModel.onAction(DashboardAction.OnChoreNameChange("A"))
        assertThat(openAddChore().form.nameError).isNull()
        assertThat(openAddChore().form.pointsError != null).isTrue()

        viewModel.onAction(DashboardAction.OnChorePointsChange("5"))
        assertThat(openAddChore().form.pointsError).isNull()
    }

    @Test
    fun `a failed create keeps the form with an error and can be sent again`() = runTest {
        choreRepository.createError = DataError.Network.VALIDATION_ERROR
        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)

        val failed = openAddChore()
        assertThat(failed.form.name).isEqualTo("Wash Dishes")
        assertThat(failed.isSaving).isEqualTo(false)
        assertThat((failed.submitError as UiText.StringResource).id).isEqualTo(Res.string.chore_create_failed)

        choreRepository.createError = null
        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.size).isEqualTo(1)
        assertThat(parentRole().addChore).isEqualTo(AddChoreState.Closed)
    }

    @Test
    fun `while saving a second tap - an edit and a dismiss are ignored`() = runTest {
        val gate = CompletableDeferred<Unit>()
        choreRepository.createGate = gate
        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(openAddChore().isSaving).isTrue()

        viewModel.onAction(DashboardAction.CreateChore)
        viewModel.onAction(DashboardAction.OnChoreNameChange("Other"))
        viewModel.onAction(DashboardAction.DismissAddChore)
        assertThat(openAddChore().form.name).isEqualTo("Wash Dishes")

        gate.complete(Unit)
        assertThat(choreRepository.createdChores.map { it.name }).containsExactly("Wash Dishes")
        assertThat(parentRole().addChore).isEqualTo(AddChoreState.Closed)
    }

    @Test
    fun `dismissing the form clears it and deletes the draft picture`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreImagePicked(NEW_CHORE_ID, byteArrayOf(1, 2, 3)))

        viewModel.onAction(DashboardAction.DismissAddChore)

        assertThat(parentRole().addChore).isEqualTo(AddChoreState.Closed)
        assertThat(choreRepository.clearedTempImages).containsExactly("/temp/fake_chore.jpg")
        viewModel.onAction(DashboardAction.OpenAddChore)
        assertThat(openAddChore()).isEqualTo(AddChoreState.Open())
    }

    @Test
    fun `choosing a preset replaces and deletes the draft picture`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreImagePicked(NEW_CHORE_ID, byteArrayOf(1, 2, 3)))

        viewModel.onAction(DashboardAction.SelectChorePreset(NEW_CHORE_ID, "dishes"))

        assertThat(openAddChore().form.iconName).isEqualTo("bundled:dishes")
        assertThat(openAddChore().form.tempImagePath).isNull()
        assertThat(choreRepository.clearedTempImages).containsExactly("/temp/fake_chore.jpg")
    }

    @Test
    fun `a refresh keeps the open form`() = runTest {
        fillAddChore()

        viewModel.onAction(DashboardAction.Refresh)

        assertThat(openAddChore().form.name).isEqualTo("Wash Dishes")
    }

    @Test
    fun `without a child the chore is not saved and never goes to the parent`() = runTest {
        authRepository.familyMembers = mutableListOf(User("parent1", "family1", "Parent", UserRole.PARENT))
        viewModel.onAction(DashboardAction.Refresh)
        assertThat(parentRole().selectedAssigneeId).isNull()

        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)

        assertThat(openAddChore().form.assigneeError != null).isTrue()
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
    }

    @Test
    fun `the first child added is selected and clears the way to save`() = runTest {
        val parent = User("parent1", "family1", "Parent", UserRole.PARENT)
        authRepository.familyMembers = mutableListOf(parent)
        viewModel.onAction(DashboardAction.Refresh)

        authRepository.familyMembers = mutableListOf(parent, User("child9", "family1", "Zoe", UserRole.CHILD))
        viewModel.onAction(DashboardAction.Refresh)
        assertThat(parentRole().selectedAssigneeId).isEqualTo("child9")

        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.single().assignedTo).isEqualTo("child9")
    }

    @Test
    fun `a refresh keeps the chosen child - also when the members cannot be loaded`() = runTest {
        viewModel.onAction(DashboardAction.SelectAssignee("child2"))
        viewModel.onAction(DashboardAction.Refresh)
        assertThat(parentRole().selectedAssigneeId).isEqualTo("child2")

        authRepository.familyMembers = mutableListOf()
        viewModel.onAction(DashboardAction.Refresh)
        assertThat(parentRole().selectedAssigneeId).isEqualTo("child2")
    }

    @Test
    fun `choosing a child clears the assignee error`() = runTest {
        authRepository.familyMembers = mutableListOf(User("parent1", "family1", "Parent", UserRole.PARENT))
        viewModel.onAction(DashboardAction.Refresh)
        fillAddChore()
        viewModel.onAction(DashboardAction.CreateChore)

        viewModel.onAction(DashboardAction.SelectAssignee("child1"))

        assertThat(openAddChore().form.assigneeError).isNull()
    }

    @Test
    fun `a weekly chore stores ISO days`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.WEEKLY))
        listOf(Res.string.day_sunday, Res.string.day_monday).forEach { label ->
            viewModel.onAction(DashboardAction.OnChoreActiveDayToggle(weekdayChips.single { it.label == label }.isoDayNumber))
        }

        viewModel.onAction(DashboardAction.CreateChore)

        assertThat(choreRepository.createdChores.single().activeDays).containsExactly(1, 7)
    }

    @Test
    fun `a weekly chore without a day is not saved until a day is chosen`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.WEEKLY))

        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
        assertThat((openAddChore().form.activeDaysError as UiText.StringResource).id).isEqualTo(Res.string.chore_active_days_missing_error)

        viewModel.onAction(DashboardAction.OnChoreActiveDayToggle(3))
        assertThat(openAddChore().form.activeDaysError).isNull()
        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.single().activeDays).containsExactly(3)
    }

    @Test
    fun `leaving weekly drops the missing day error`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.WEEKLY))
        viewModel.onAction(DashboardAction.CreateChore)

        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.MONTHLY))
        viewModel.onAction(DashboardAction.CreateChore)

        assertThat(choreRepository.createdChores.single().recurrence).isEqualTo(Recurrence.MONTHLY)
    }

    private fun openTimeWindow() {
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.CUSTOM))
        viewModel.onAction(DashboardAction.OnChoreWindowStartChange("08:00"))
        viewModel.onAction(DashboardAction.OnChoreWindowEndChange("10:00"))
    }

    @Test
    fun `a chore with a time window is saved with its penalty`() = runTest {
        fillAddChore()
        openTimeWindow()
        viewModel.onAction(DashboardAction.OnChorePenaltyChange(" 5 "))

        viewModel.onAction(DashboardAction.CreateChore)

        assertThat(choreRepository.createdChores.single().penalty).isEqualTo(5)
    }

    @Test
    fun `an invalid penalty keeps the form open with the error until it is changed`() = runTest {
        fillAddChore()
        openTimeWindow()
        viewModel.onAction(DashboardAction.OnChorePenaltyChange("1001"))

        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
        assertThat((openAddChore().form.penaltyError as UiText.StringResource).id).isEqualTo(Res.string.chore_points_too_high_error)

        viewModel.onAction(DashboardAction.OnChorePenaltyChange("100"))
        assertThat(openAddChore().form.penaltyError).isNull()
    }

    @Test
    fun `a penalty typed before the time window went away is not saved`() = runTest {
        fillAddChore()
        openTimeWindow()
        viewModel.onAction(DashboardAction.OnChorePenaltyChange("abc"))
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.DAILY))

        viewModel.onAction(DashboardAction.CreateChore)

        assertThat(choreRepository.createdChores.single().penalty).isEqualTo(0)
    }

    @Test
    fun `changing the recurrence drops the fields that are no longer shown`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.WEEKLY))
        viewModel.onAction(DashboardAction.OnChoreActiveDayToggle(1))
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.CUSTOM))
        viewModel.onAction(DashboardAction.OnChoreWindowStartChange("13:00"))
        viewModel.onAction(DashboardAction.OnChoreWindowEndChange("12:00"))
        assertThat(openAddChore().form.timeWindowError != null).isTrue()

        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.DAILY))
        viewModel.onAction(DashboardAction.CreateChore)

        val created = choreRepository.createdChores.single()
        assertThat(created.activeDays.isEmpty()).isTrue()
        assertThat(created.activeWindowStart).isNull()
        assertThat(created.activeWindowEnd).isNull()
    }

    @Test
    fun `a time window that ends before it starts blocks saving`() = runTest {
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.CUSTOM))
        viewModel.onAction(DashboardAction.OnChoreWindowStartChange("13:00"))
        viewModel.onAction(DashboardAction.OnChoreWindowEndChange("12:00"))
        assertThat(openAddChore().form.timeWindowError != null).isTrue()

        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
    }

    @Test
    fun `a due date in the past blocks saving`() = runTest {
        timeProvider.staticTime = 1761400000000L
        fillAddChore()
        viewModel.onAction(DashboardAction.OnChoreRecurrenceChange(Recurrence.CUSTOM))
        viewModel.onAction(DashboardAction.OnChoreDueDateChange("2020-01-01"))
        assertThat(openAddChore().form.dueDateError != null).isTrue()

        viewModel.onAction(DashboardAction.CreateChore)
        assertThat(choreRepository.createdChores.isEmpty()).isTrue()
    }

    @Test
    fun `Logout action sends Logout event`() = runTest {
        viewModel.events.test {
            viewModel.onAction(DashboardAction.Logout)
            val event = awaitItem()
            assertThat(event is DashboardEvent.Logout).isEqualTo(true)
            val logoutEvent = event as DashboardEvent.Logout
            assertThat(logoutEvent.familyId).isEqualTo("family1")
            assertThat(logoutEvent.isServerOnline).isEqualTo(true)
        }
    }

    @Test
    fun `AddMember success adds user and shows QR`() = runTest {
        viewModel.state.test {
            awaitItem() // Initial Success
            viewModel.onAction(DashboardAction.AddMember("Charlie", UserRole.CHILD, "1234"))
            
            // Should show loading state/flag if implemented, but here it's fast
            val stateAfterAdd = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(stateAfterAdd.role.inviteQrContent != null).isEqualTo(true)
            assertThat(authRepository.familyMembers.any { it.nickname == "Charlie" }).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `AddMember parent enforces PIN and shows QR`() = runTest {
        viewModel.state.test {
            awaitItem() // Initial Success
            // Attempt to add parent with PIN
            viewModel.onAction(DashboardAction.AddMember("NewParent", UserRole.PARENT, "1234"))
            
            val stateAfterAdd = awaitItem() as DashboardState.Success<ParentRoleState>
            val newParent = authRepository.familyMembers.find { it.nickname == "NewParent" }
            assertThat(newParent != null).isEqualTo(true)
            assertThat(newParent!!.role).isEqualTo(UserRole.PARENT)
            assertThat(newParent.requiresPin).isEqualTo(true)
            assertThat(stateAfterAdd.role.inviteQrContent != null).isEqualTo(true)
            // Role comes from the created user, not the (still stale) member list.
            assertThat(stateAfterAdd.role.inviteQrContent!!.contains("\"role\":\"PARENT\"")).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ShowInviteQr generates QR content`() = runTest {
        viewModel.state.test {
            awaitItem()
            viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.inviteQrContent != null).isEqualTo(true)
            assertThat(state.role.inviteQrContent!!.contains("child1")).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `DismissInviteQr clears QR content`() = runTest {
        viewModel.state.test {
            awaitItem()
            viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
            awaitItem()
            
            viewModel.onAction(DashboardAction.DismissInviteQr)
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.inviteQrContent).isEqualTo(null)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun inviteQr() = (viewModel.state.value as DashboardState.Success<ParentRoleState>).role.inviteQrContent

    /** The visible screen: without one an open invite is not checked. */
    private fun TestScope.showScreen(): Job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

    @Test
    fun `the invite QR closes once a device joined with it`() = runTest {
        showScreen()
        authRepository.inviteAnswer = Result.Success(InviteStatus.ACTIVE)
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
        advanceTimeBy(10_000)
        assertThat(inviteQr()!!.contains("token123")).isTrue()

        authRepository.inviteAnswer = Result.Success(InviteStatus.USED)
        advanceTimeBy(3_001)
        assertThat(inviteQr()).isEqualTo(null)

        val checks = authRepository.inviteChecks.size
        advanceTimeBy(10_000)
        assertThat(authRepository.inviteChecks.size).isEqualTo(checks)
    }

    @Test
    fun `an expired invite is replaced by a new code for the same member`() = runTest {
        showScreen()
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))

        authRepository.inviteAnswer = Result.Success(InviteStatus.EXPIRED)
        authRepository.nextError = DataError.Network.SERVER_ERROR
        advanceTimeBy(3_001)
        assertThat(inviteQr()!!.contains("token123")).isTrue() // no new code yet: tried again

        authRepository.nextError = null
        authRepository.nextPairingToken = "token456"
        advanceTimeBy(3_000)
        authRepository.inviteAnswer = Result.Success(InviteStatus.ACTIVE)
        advanceTimeBy(3_000)

        assertThat(inviteQr()!!.contains("token456")).isTrue()
        assertThat(inviteQr()!!.contains("child1")).isTrue()
        assertThat(inviteQr()!!.contains("\"role\":\"CHILD\"")).isTrue()
        assertThat(authRepository.inviteChecks.last()).isEqualTo("token456")
        viewModel.onAction(DashboardAction.DismissInviteQr)
    }

    @Test
    fun `the invite QR stays while the server does not answer`() = runTest {
        showScreen()
        authRepository.inviteAnswer = Result.Error(DataError.Network.NO_INTERNET)
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))

        advanceTimeBy(10_000)

        assertThat(inviteQr()!!.contains("token123")).isTrue()
        assertThat(authRepository.inviteChecks.size).isEqualTo(3)
        viewModel.onAction(DashboardAction.DismissInviteQr)
    }

    @Test
    fun `a closed invite QR is not checked and does not come back`() = runTest {
        showScreen()
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
        viewModel.onAction(DashboardAction.DismissInviteQr)

        authRepository.inviteAnswer = Result.Success(InviteStatus.EXPIRED)
        advanceTimeBy(10_000)

        assertThat(inviteQr()).isEqualTo(null)
        assertThat(authRepository.inviteChecks.size).isEqualTo(0)
    }

    @Test
    fun `no new invite code is made in the background and an expired one is replaced on return`() = runTest {
        val screen = showScreen()
        authRepository.inviteAnswer = Result.Success(InviteStatus.EXPIRED)
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
        authRepository.nextPairingToken = "token456"
        screen.cancel()

        advanceTimeBy(600_000)
        assertThat(authRepository.inviteChecks.size).isEqualTo(0)
        assertThat(inviteQr()!!.contains("token123")).isTrue()

        showScreen()
        runCurrent()
        assertThat(inviteQr()!!.contains("token456")).isTrue()
        viewModel.onAction(DashboardAction.DismissInviteQr)
    }

    @Test
    fun `an invite QR lost to a failed reload does not open again by itself`() = runTest {
        showScreen()
        viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
        authRepository.inviteAnswer = Result.Success(InviteStatus.EXPIRED)
        authRepository.currentUserError = DataError.Network.SERVER_ERROR
        viewModel.onAction(DashboardAction.Refresh)
        assertThat(viewModel.state.value is DashboardState.Error).isTrue()
        authRepository.currentUserError = null
        viewModel.onAction(DashboardAction.Refresh)

        advanceTimeBy(10_000)

        assertThat(inviteQr()).isEqualTo(null)
        assertThat(authRepository.inviteChecks.size).isEqualTo(0)
    }

    @Test
    fun `ChangeLanguage action persists language and updates state`() = runTest {
        viewModel.state.test {
            awaitItem() // Initial Success
            
            viewModel.onAction(DashboardAction.ChangeLanguage(AppLanguage.ARABIC))
            
            // State should update via observation
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.shared.language).isEqualTo(AppLanguage.ARABIC)
            assertThat(tokenStorage.language.value).isEqualTo(AppLanguage.ARABIC.isoCode)
            
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `AddMember in offline mode adds user and does NOT show QR`() = runTest {
        tokenStorage.setOfflineMode(true)
        
        viewModel.onAction(DashboardAction.Refresh)

        viewModel.state.test {
            // Skip until we get Success with offline mode
            var state = awaitItem()
            while (state !is DashboardState.Success || !state.shared.isOfflineMode) {
                state = awaitItem()
            }
            
            viewModel.onAction(DashboardAction.AddMember("Charlie", UserRole.CHILD, "1234"))
            
            // Skip until adding is done and members are refreshed
            while (state !is DashboardState.Success || state.role.addMemberForm.isAdding || state.shared.familyMembers.none { it.nickname == "Charlie" }) {
                state = awaitItem()
            }
            
            val finalState = state as DashboardState.Success<ParentRoleState>
            assertThat(finalState.role.inviteQrContent).isEqualTo(null)
            assertThat(authRepository.familyMembers.any { it.nickname == "Charlie" }).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `AddMember when server unreachable and NOT offline is blocked`() = runTest {
        connectivityRepository.isServerReachable.value = false
        tokenStorage.setOfflineMode(false)
        
        viewModel.state.test {
            awaitItem() // Skip initial Success
            
            viewModel.onAction(DashboardAction.AddMember("Charlie", UserRole.CHILD, "1234"))
            
            // authRepository.addFamilyMember should NOT be called
            // Actually, in the current implementation, it just returns without doing anything.
            // So the state won't even change to "isAddingMember = true".
            
            assertThat(authRepository.familyMembers.any { it.nickname == "Charlie" }).isEqualTo(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Connectivity changes update state`() = runTest {
        viewModel.state.test {
            awaitItem()
            connectivityRepository.isServerReachable.value = false
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.shared.isServerReachable).isEqualTo(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `Error state when current user fails`() = runTest {
        authRepository.currentUser = null
        val newViewModel = ParentDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = observeConnectivityUseCase,
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            profilePictureRepository = profilePictureRepository,
            behaviorRepository = FakeBehaviorRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, FakeBehaviorRepository(), rewardRepository, authRepository, tokenStorage),
            hardwareAvailabilityRepository = hardwareAvailabilityRepository,
            logger = Logger.withTag("DashboardViewModelTest"),
            timeProvider = timeProvider
        )
        newViewModel.state.test {
            val state = awaitItem()
            assertThat(state is DashboardState.Error).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `enabling requiresPin for child opens pin setup dialog`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.UpdateUserPinRequirement("child1", true))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            val dialog = state.role.pinDialog as PinDialogState.Open
            assertThat(dialog.target.id).isEqualTo("child1")
            assertThat(dialog.mode).isEqualTo(PinDialogMode.SET_UP)
            // The flag should NOT be toggled until a PIN is set
            assertThat(authRepository.updatePinRequirementCalls.isEmpty()).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `confirming child pin setup calls setupPin and enables requirement`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.UpdateUserPinRequirement("child1", true))
            awaitItem() // dialog opened
            viewModel.onAction(DashboardAction.OnPinSetupDraftChange("12345"))
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

            assertThat(authRepository.setupPinCalls.size).isEqualTo(1)
            assertThat(authRepository.setupPinCalls[0].second).isEqualTo("12345")
            assertThat(authRepository.updatePinRequirementCalls.contains("child1" to true)).isEqualTo(true)

            val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
            assertThat(state.role.pinDialog).isEqualTo(PinDialogState.Closed)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `confirming child pin setup with invalid length sets error`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.UpdateUserPinRequirement("child1", true))
            awaitItem() // dialog opened
            viewModel.onAction(DashboardAction.OnPinSetupDraftChange("123"))
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

            val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
            assertThat((state.role.pinDialog as PinDialogState.Open).error != null).isEqualTo(true)
            assertThat(authRepository.setupPinCalls.isEmpty()).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ChangeMemberPin opens dialog in change mode`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.ChangeMemberPin("child1"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            val dialog = state.role.pinDialog as PinDialogState.Open
            assertThat(dialog.target.id).isEqualTo("child1")
            assertThat(dialog.mode).isEqualTo(PinDialogMode.CHANGE)
            assertThat(authRepository.updatePinRequirementCalls.isEmpty()).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ChangeMemberPin for parent member opens dialog`() = runTest {
        authRepository.familyMembers.add(User("parent1", "family1", "Parent", UserRole.PARENT))
        authRepository.familyMembers.add(User("parent2", "family1", "OtherParent", UserRole.PARENT))
        val newViewModel = ParentDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = observeConnectivityUseCase,
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            profilePictureRepository = profilePictureRepository,
            behaviorRepository = FakeBehaviorRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, FakeBehaviorRepository(), rewardRepository, authRepository, tokenStorage),
            hardwareAvailabilityRepository = hardwareAvailabilityRepository,
            logger = Logger.withTag("DashboardViewModelTest"),
            timeProvider = timeProvider
        )
        testDispatcher.scheduler.advanceUntilIdle()

        newViewModel.onAction(DashboardAction.ChangeMemberPin("parent1"))

        val state = newViewModel.state.value as DashboardState.Success<ParentRoleState>
        val dialog = state.role.pinDialog as PinDialogState.Open
        assertThat(dialog.target.id).isEqualTo("parent1")
        assertThat(dialog.mode).isEqualTo(PinDialogMode.CHANGE)
    }

    @Test
    fun `confirming pin change for another parent does not emit Logout event`() = runTest {
        authRepository.familyMembers.add(User("parent2", "family1", "OtherParent", UserRole.PARENT))
        viewModel.onAction(DashboardAction.Refresh)
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.events.test {
            viewModel.onAction(DashboardAction.ChangeMemberPin("parent2"))
            viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

            val event = awaitItem()
            assertThat(event is DashboardEvent.ShowMessage).isEqualTo(true)
        }
    }

    @Test
    fun `confirming pin change for another user does not enable requirement and shows message`() = runTest {
        viewModel.events.test {
            viewModel.onAction(DashboardAction.ChangeMemberPin("child1"))
            viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

            assertThat(authRepository.setupPinCalls.size).isEqualTo(1)
            assertThat(authRepository.setupPinCalls[0].second).isEqualTo("5678")
            // Reset must NOT touch requiresPin
            assertThat(authRepository.updatePinRequirementCalls.isEmpty()).isEqualTo(true)

            val event = awaitItem()
            assertThat(event is DashboardEvent.ShowMessage).isEqualTo(true)
        }
        val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
        assertThat(state.role.pinDialog).isEqualTo(PinDialogState.Closed)
    }

    @Test
    fun `confirming pin change for own user emits Logout event`() = runTest {
        authRepository.familyMembers.add(User("parent1", "family1", "Parent", UserRole.PARENT))
        viewModel.onAction(DashboardAction.Refresh)
        viewModel.events.test {
            viewModel.onAction(DashboardAction.ChangeMemberPin("parent1"))
            viewModel.onAction(DashboardAction.OnPinSetupDraftChange("9999"))
            viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

            assertThat(authRepository.setupPinCalls.size).isEqualTo(1)
            assertThat(authRepository.setupPinCalls[0].second).isEqualTo("9999")

            val event = awaitItem()
            assertThat(event is DashboardEvent.Logout).isEqualTo(true)
            val logoutEvent = event as DashboardEvent.Logout
            assertThat(logoutEvent.familyId).isEqualTo("family1")
            assertThat(logoutEvent.isServerOnline).isEqualTo(true)
        }
    }

    private fun pinDialog() = parentRole().pinDialog as PinDialogState.Open

    @Test
    fun `a reload while changing a PIN keeps the dialog and leaves the PIN requirement alone`() = runTest {
        viewModel.onAction(DashboardAction.ChangeMemberPin("child1"))
        viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))
        viewModel.onAction(DashboardAction.TogglePinSetupVisibility)
        val before = pinDialog()

        viewModel.onAction(DashboardAction.Refresh)
        assertThat(pinDialog()).isEqualTo(before)
        viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

        assertThat(authRepository.setupPinCalls).containsExactly("child1" to "5678")
        assertThat(authRepository.updatePinRequirementCalls.isEmpty()).isTrue()
    }

    @Test
    fun `a reload while setting up a PIN still turns the requirement on`() = runTest {
        viewModel.onAction(DashboardAction.UpdateUserPinRequirement("child1", true))
        viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))

        viewModel.onAction(DashboardAction.Refresh)
        viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

        assertThat(authRepository.setupPinCalls).containsExactly("child1" to "5678")
        assertThat(authRepository.updatePinRequirementCalls).containsExactly("child1" to true)
    }

    @Test
    fun `a reload while the PIN is being saved keeps it saving and a second tap saves nothing`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        authRepository.setupPinGate = gate
        viewModel.onAction(DashboardAction.ChangeMemberPin("child1"))
        viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))
        viewModel.onAction(DashboardAction.ConfirmChildPinSetup)

        viewModel.onAction(DashboardAction.Refresh)
        assertThat(pinDialog().isSaving).isTrue()
        viewModel.onAction(DashboardAction.ConfirmChildPinSetup)
        gate.complete(Unit)

        assertThat(authRepository.setupPinCalls.size).isEqualTo(1)
        assertThat(parentRole().pinDialog).isEqualTo(PinDialogState.Closed)
    }

    @Test
    fun `a late PIN failure does not show on another member's dialog`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        authRepository.setupPinGate = gate
        authRepository.setupPinResult = Result.Error(DataError.Network.SERVER_ERROR)
        viewModel.onAction(DashboardAction.ChangeMemberPin("child1"))
        viewModel.onAction(DashboardAction.OnPinSetupDraftChange("5678"))
        viewModel.onAction(DashboardAction.ConfirmChildPinSetup)
        viewModel.onAction(DashboardAction.DismissChildPinSetup)
        viewModel.onAction(DashboardAction.ChangeMemberPin("child2"))

        gate.complete(Unit)

        assertThat(pinDialog().target.id).isEqualTo("child2")
        assertThat(pinDialog().error).isNull()
    }

    @Test
    fun `ShowPictureSourceDialog sets pictureTarget`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.pictureTarget?.id).isEqualTo("child1")
            assertThat(state.role.showPresetPicker).isEqualTo(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `StartCameraCapture then granted permission opens the camera for the picture target and resets the request count`() = runTest {
        viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))
        viewModel.onAction(DashboardAction.StartCameraCapture)
        val requested = viewModel.state.value as DashboardState.Success<ParentRoleState>
        assertThat(requested.shared.cameraPermissionRequestCount).isEqualTo(1)

        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = true))

        val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(true)
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(0)
        assertThat(state.role.pictureTarget?.id).isEqualTo("child1")
    }

    @Test
    fun `double tap on Camera asks for the camera permission once`() = runTest {
        viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))

        viewModel.onAction(DashboardAction.StartCameraCapture)
        viewModel.onAction(DashboardAction.StartCameraCapture)

        val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(1)
    }

    @Test
    fun `denied camera permission keeps the picture source dialog open and resets the request count`() = runTest {
        viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))
        viewModel.onAction(DashboardAction.StartCameraCapture)

        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = false))

        val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(false)
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(0)
        assertThat(state.role.pictureTarget?.id).isEqualTo("child1")
    }

    @Test
    fun `DismissPictureSourceDialog clears pictureTarget`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))
            awaitItem()
            viewModel.onAction(DashboardAction.DismissPictureSourceDialog)
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.pictureTarget).isEqualTo(null)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ShowPresetPicker after source dialog opens preset picker`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.ShowPictureSourceDialog("child1"))
            awaitItem()
            viewModel.onAction(DashboardAction.ShowPresetPicker)
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.showPresetPicker).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `SelectPresetAvatar saves preset and updates member pictures`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.events.test {
                viewModel.onAction(DashboardAction.SelectPresetAvatar("child1", "1"))

                assertThat(profilePictureRepository.presetSaves.size).isEqualTo(1)
                assertThat(profilePictureRepository.presetSaves[0]).isEqualTo("child1" to "1")

                val event = awaitItem()
                assertThat(event is DashboardEvent.ShowMessage).isEqualTo(true)
            }

            val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
            assertThat(state.role.pictureTarget).isEqualTo(null)
            assertThat(state.role.memberPictures["child1"]).isEqualTo("bundled:1")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `OnPickedImage saves custom picture and updates member pictures`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.events.test {
                val fakeImageBytes = byteArrayOf(1, 2, 3)
                viewModel.onAction(DashboardAction.OnPickedImage("child1", fakeImageBytes))

                assertThat(profilePictureRepository.customSaves.size).isEqualTo(1)
                assertThat(profilePictureRepository.customSaves[0].first).isEqualTo("child1")
                assertThat(profilePictureRepository.customSaves[0].second).isEqualTo(fakeImageBytes)

                val event = awaitItem()
                assertThat(event is DashboardEvent.ShowMessage).isEqualTo(true)
            }

            val state = viewModel.state.value as DashboardState.Success<ParentRoleState>
            assertThat(state.role.pictureTarget).isEqualTo(null)
            assertThat(state.role.memberPictures["child1"]).isEqualTo("/fake/path/for/child1.jpg")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ShowChoreImageSourceDialog sets choreImageTarget`() = runTest {
        choreRepository.chores.value = listOf(
            Chore("chore1", "family1", "Clean Room", null, 10, ChoreStatus.PENDING, "child1", "parent1", 0L, 0L)
        )
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.ShowChoreImageSourceDialog("chore1"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.choreImageTarget).isEqualTo("chore1")
            assertThat(state.role.showChorePresetPicker).isEqualTo(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `ShowChoreImageSourceDialog with NEW_CHORE sets choreImageTarget`() = runTest {
        viewModel.state.test {
            awaitItem() // initial
            viewModel.onAction(DashboardAction.OpenAddChore)
            awaitItem() // form open
            viewModel.onAction(DashboardAction.ShowChoreImageSourceDialog("NEW_CHORE"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.choreImageTarget).isEqualTo("NEW_CHORE")
            assertThat(state.role.showChorePresetPicker).isEqualTo(false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `SelectChorePreset saves preset image for chore`() = runTest {
        choreRepository.chores.value = listOf(
            Chore("chore1", "family1", "Clean Room", null, 10, ChoreStatus.PENDING, "child1", "parent1", 0L, 0L)
        )
        viewModel.state.test {
            awaitItem() // initial
            viewModel.events.test {
                viewModel.onAction(DashboardAction.SelectChorePreset("chore1", "clean"))
                val event = awaitItem()
                assertThat(event is DashboardEvent.ShowMessage).isEqualTo(true)
            }
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.choreImageTarget).isEqualTo(null)
            assertThat(state.shared.choreImages["chore1"]).isEqualTo("bundled:clean")
            cancelAndIgnoreRemainingEvents()
        }
    }
    @Test
    fun `invite QR for a child member carries the member role`() = runTest {
        viewModel.state.test {
            awaitItem()
            viewModel.onAction(DashboardAction.ShowInviteQr("child1"))
            val state = awaitItem() as DashboardState.Success<ParentRoleState>
            assertThat(state.role.inviteQrContent!!.contains("\"role\":\"CHILD\"")).isEqualTo(true)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `child-only actions are ignored by the parent dashboard`() = runTest {
        val chore = Chore(
            id = "c1", familyId = "family1", name = "Test", description = null, points = 5,
            status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1", createdAt = 0L, updatedAt = 0L
        )
        choreRepository.chores.value = listOf(chore)

        viewModel.onAction(DashboardAction.RequestApproval("c1"))

        assertThat(choreRepository.chores.value.first { it.id == "c1" }.status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `ChangeTab accepts parent tabs and rejects child tabs`() = runTest {
        viewModel.onAction(DashboardAction.ChangeTab(BehaviorRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ParentRoleState>).shared.currentTab).isEqualTo(BehaviorRoute)

        viewModel.onAction(DashboardAction.ChangeTab(ChildTodayRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ParentRoleState>).shared.currentTab).isEqualTo(BehaviorRoute)

        viewModel.onAction(DashboardAction.ChangeTab(HistoryRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ParentRoleState>).shared.currentTab).isEqualTo(BehaviorRoute)
    }

    @Test
    fun `signed-in child on the parent dashboard emits RoleMismatch and exposes no parent state`() = runTest {
        authRepository.currentUser = User("child1", "family1", "Alice", UserRole.CHILD, 100)
        val mismatched = ParentDashboardViewModel(
            authRepository = authRepository,
            transactionRepository = transactionRepository,
            choreRepository = choreRepository,
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = observeConnectivityUseCase,
            connectivityRepository = connectivityRepository,
            choreGenerationUseCase = org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
            appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
            profilePictureRepository = profilePictureRepository,
            behaviorRepository = FakeBehaviorRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, FakeBehaviorRepository(), rewardRepository, authRepository, tokenStorage),
            hardwareAvailabilityRepository = hardwareAvailabilityRepository,
            logger = Logger.withTag("DashboardViewModelTest"),
            timeProvider = timeProvider
        )

        mismatched.events.test {
            assertThat(awaitItem()).isEqualTo(DashboardEvent.RoleMismatch(UserRole.CHILD))
        }
        assertThat(mismatched.state.value is DashboardState.Success).isEqualTo(false)
    }

    @Test
    fun `parent viewing a legacy chore with only a proof pointer sees one submission`() = runTest {
        val legacy = Chore(
            id = "c9", familyId = "family1", name = "Legacy", description = null, points = 5,
            status = ChoreStatus.PENDING_APPROVAL, assignedTo = "child1", createdBy = "parent1",
            createdAt = 1L, updatedAt = 2L, requiresPhotoProof = true, proofFileId = "family1/c9/p.jpg"
        )

        viewModel.onAction(DashboardAction.ViewPhotoProof(legacy))

        val viewer = (viewModel.state.value as DashboardState.Success<ParentRoleState>).shared.proofViewer!!
        assertThat(viewer.submissions.map { it.fileId }).isEqualTo(listOf("family1/c9/p.jpg"))
        assertThat(viewer.image is ProofImage.Loaded).isEqualTo(true)
        assertThat(choreRepository.downloadedProofs).isEqualTo(listOf("family1/c9/p.jpg"))
    }
}

internal class FakeHardwareAvailabilityRepository : HardwareAvailabilityRepository {
    var hasCameraResult: Boolean = true

    override fun hasCamera(): Boolean = hasCameraResult
}

internal class FakeProfilePictureRepository : ProfilePictureRepository {
    val pictures = mutableMapOf<String, String>()
    val presetSaves = mutableListOf<Pair<String, String>>()
    val customSaves = mutableListOf<Pair<String, ByteArray>>()

    override suspend fun getProfilePicture(userId: String): String? = pictures[userId]

    override suspend fun saveCustomPicture(userId: String, imageBytes: ByteArray): EmptyResult<DataError.Local> {
        customSaves.add(userId to imageBytes)
        // Store a fake path to represent the saved bytes in tests
        val fakePath = "/fake/path/for/${userId}.jpg"
        pictures[userId] = fakePath
        return Result.Success(Unit)
    }

    override suspend fun savePreset(userId: String, presetKey: String): EmptyResult<DataError.Local> {
        presetSaves.add(userId to presetKey)
        pictures[userId] = "bundled:$presetKey"
        return Result.Success(Unit)
    }
}
