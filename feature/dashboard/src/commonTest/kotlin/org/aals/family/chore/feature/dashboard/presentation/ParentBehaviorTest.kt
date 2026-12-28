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
import familychore.core.generated.resources.behavior_changed_error
import familychore.core.generated.resources.behavior_gone_error
import familychore.core.generated.resources.behavior_name_invalid_error
import familychore.core.generated.resources.behavior_note_too_long_error
import familychore.core.generated.resources.behavior_points_given
import familychore.core.generated.resources.behavior_remove_failed_error
import familychore.core.generated.resources.behavior_save_failed_error
import familychore.core.generated.resources.chore_points_too_high_error
import familychore.core.generated.resources.sync_refused_points
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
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
class ParentBehaviorTest {

    private val rewardRepository = FakeRewardRepository()

    private val auth = FakeAuthRepository()
    private val ledger = FakeTransactionRepository()
    private val behaviors = FakeBehaviorRepository()
    private val chores = FakeChoreRepository()
    private val time = FakeTimeProvider(1000L)
    private val lying = BehaviorItem("b1", "family1", "Lying", -5, 1L)
    private val sara = User("child1", "family1", "Sara", UserRole.CHILD)
    private val omar = User("child2", "family1", "Omar", UserRole.CHILD)
    private val parent = User("parent1", "family1", "Mama", UserRole.PARENT)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        auth.currentUser = parent
        auth.familyMembers = mutableListOf(parent, sara, omar)
        behaviors.behaviors.value = listOf(lying)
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
            rewardRepository = rewardRepository,
            observeConnectivityUseCase = ObserveConnectivityUseCase(storage, connectivity),
            connectivityRepository = connectivity,
            choreGenerationUseCase = ChoreGenerationUseCase(chores, preferences, time),
            appPreferences = preferences,
            profilePictureRepository = FakeProfilePictureRepository(),
            behaviorRepository = behaviors,
            hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
            filterChoresForUser = FilterChoresForUserUseCase(),
            pendingCounts = PendingCountsUseCase(),
            syncFamily = syncFamilyUseCase(chores, ledger, behaviors, rewardRepository, auth, storage),
            logger = Logger.withTag("ParentBehaviorTest"),
            timeProvider = time,
        )
    }

    private val ParentDashboardViewModel.role get() = (state.value as DashboardState.Success<ParentRoleState>).role
    private inline fun <reified T : BehaviorDialogState> ParentDashboardViewModel.dialog() = role.behaviorDialog as T
    private fun UiText?.id(): StringResource? = (this as? UiText.StringResource)?.id

    @Test
    fun `with several children none is chosen and Add Chore has its own choice`() = runTest {
        val viewModel = createViewModel()
        assertThat(viewModel.role.behaviorChildId).isNull()
        assertThat(viewModel.role.behaviorItems).containsExactly(lying)

        viewModel.onAction(BehaviorAction.OpenGive(lying))
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)

        viewModel.onAction(DashboardAction.SelectAssignee("child1"))
        viewModel.onAction(BehaviorAction.SelectChild("child2"))
        assertThat(viewModel.role.selectedAssigneeId).isEqualTo("child1")
        assertThat(viewModel.role.behaviorChildId).isEqualTo("child2")
    }

    @Test
    fun `an only child is chosen`() = runTest {
        auth.familyMembers = mutableListOf(parent, sara)
        assertThat(createViewModel().role.behaviorChildId).isEqualTo("child1")
    }

    @Test
    fun `points are saved after the confirmation with all details`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.SelectChild("child2"))
        viewModel.onAction(BehaviorAction.OpenGive(lying))
        viewModel.onAction(BehaviorAction.OnCommentChange(" About homework "))
        assertThat(ledger.addedTransactions).isEmpty()

        viewModel.events.test {
            viewModel.onAction(BehaviorAction.ConfirmGive)
            val message = (awaitItem() as DashboardEvent.ShowMessage).message as UiText.StringResource
            assertThat(message.id).isEqualTo(Res.string.behavior_points_given)
            assertThat(message.args[1]).isEqualTo("Omar")
        }

        val saved = ledger.addedTransactions.single()
        assertThat(IdValidator.validate(saved.id)).isNull()
        assertThat(saved).isEqualTo(
            Transaction(
                saved.id, "family1", "child2", "parent1", -5, TransactionType.PENALTY, 1000L, "Lying",
                behaviorId = "b1", comment = "About homework"
            )
        )
        assertThat(ledger.awaitedStatuses.isEmpty()).isTrue()
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a double tap gives the points once and the dialog stays while saving`() = runTest {
        ledger.addGate = CompletableDeferred()
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.SelectChild("child1"))
        viewModel.onAction(BehaviorAction.OpenGive(lying))
        viewModel.onAction(BehaviorAction.ConfirmGive)
        viewModel.onAction(BehaviorAction.ConfirmGive)
        viewModel.onAction(BehaviorAction.DismissDialog)
        assertThat(viewModel.role.behaviorDialog.isSaving).isTrue()

        ledger.addGate?.complete(Unit)
        assertThat(ledger.addedTransactions.size).isEqualTo(1)
    }

    @Test
    fun `refused points show one message`() = runTest {
        ledger.addError = DataError.Network.VALIDATION_ERROR
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.SelectChild("child1"))
        viewModel.onAction(BehaviorAction.OpenGive(lying))

        viewModel.events.test {
            viewModel.onAction(BehaviorAction.ConfirmGive)
            assertThat(awaitItem()).isMessage(Res.string.sync_refused_points)
            expectNoEvents()
        }
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a note over 400 characters is not saved`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.SelectChild("child1"))
        viewModel.onAction(BehaviorAction.OpenGive(lying))
        viewModel.onAction(BehaviorAction.OnCommentChange("x".repeat(401)))
        viewModel.onAction(BehaviorAction.ConfirmGive)

        assertThat(viewModel.dialog<BehaviorDialogState.Give>().commentError.id()).isEqualTo(Res.string.behavior_note_too_long_error)
        assertThat(ledger.addedTransactions).isEmpty()
    }

    @Test
    fun `points are given back once`() = runTest {
        val deduction = Transaction("d1", "family1", "child1", "parent1", -5, TransactionType.PENALTY, 1L, "Lying", behaviorId = "b1")
        ledger.transactions.value = listOf(deduction)
        val viewModel = createViewModel()

        viewModel.onAction(BehaviorAction.OpenGiveBack("d1"))
        viewModel.onAction(BehaviorAction.OnCommentChange("Said sorry"))
        viewModel.onAction(BehaviorAction.ConfirmGiveBack)

        val giveBack = ledger.addedTransactions.single()
        assertThat(giveBack.amount).isEqualTo(5)
        assertThat(giveBack.revertsId).isEqualTo("d1")
        assertThat(giveBack.comment).isEqualTo("Said sorry")

        viewModel.onAction(BehaviorAction.OpenGiveBack("d1"))
        viewModel.onAction(BehaviorAction.OpenGiveBack(giveBack.id))
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `points another parent gave back meanwhile are not given again`() = runTest {
        val deduction = Transaction("d1", "family1", "child1", "parent1", -5, TransactionType.PENALTY, 1L, "Lying", behaviorId = "b1")
        ledger.transactions.value = listOf(deduction)
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenGiveBack("d1"))
        ledger.transactions.value += deduction.copy(id = "d1_back", amount = 5, revertsId = "d1")

        viewModel.onAction(BehaviorAction.ConfirmGiveBack)

        assertThat(ledger.addedTransactions).isEmpty()
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a chore penalty cannot be given back`() = runTest {
        ledger.transactions.value = listOf(Transaction("c1", "family1", "child1", "parent1", -5, TransactionType.PENALTY, 1L, "Dishes"))
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenGiveBack("c1"))
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a new behavior is checked while typing and saved with its sign`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenAdd)
        viewModel.onAction(BehaviorAction.OnNameChange("Late 2"))
        viewModel.onAction(BehaviorAction.OnPointsChange("1001"))
        assertThat(viewModel.dialog<BehaviorDialogState.Edit>().nameError.id()).isEqualTo(Res.string.behavior_name_invalid_error)
        assertThat(viewModel.dialog<BehaviorDialogState.Edit>().pointsError.id()).isEqualTo(Res.string.chore_points_too_high_error)
        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.behaviors.value).containsExactly(lying)

        viewModel.onAction(BehaviorAction.OnNameChange(" كذب "))
        viewModel.onAction(BehaviorAction.OnPointsChange("7"))
        viewModel.onAction(BehaviorAction.OnKindChange(isPositive = false))
        viewModel.onAction(BehaviorAction.SaveBehavior)

        val added = viewModel.role.behaviorItems.last()
        assertThat(added).isEqualTo(BehaviorItem(added.id, "family1", "كذب", -7, 1000L))
        assertThat(IdValidator.validate(added.id)).isNull()
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `changing only the points of a default keeps its stored name`() = runTest {
        val rudeness = BehaviorItem("b2", "family1", BehaviorDefaults.RUDENESS, -10, 2L)
        behaviors.behaviors.value = listOf(rudeness)
        val viewModel = createViewModel()

        viewModel.onAction(BehaviorAction.OpenEdit(rudeness))
        viewModel.onAction(BehaviorAction.OnPointsChange("12"))
        viewModel.onAction(BehaviorAction.SaveBehavior)

        assertThat(behaviors.behaviors.value).containsExactly(rudeness.copy(points = -12))
    }

    @Test
    fun `a failed save keeps the form and its id for the next try`() = runTest {
        behaviors.error = DataError.Network.NO_INTERNET
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenAdd)
        viewModel.onAction(BehaviorAction.OnNameChange("Sharing"))
        viewModel.onAction(BehaviorAction.SaveBehavior)

        val form = viewModel.dialog<BehaviorDialogState.Edit>()
        assertThat(form.saveError.id()).isEqualTo(Res.string.behavior_save_failed_error)
        assertThat(form.name).isEqualTo("Sharing")

        behaviors.error = null
        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.behaviors.value.last().id).isEqualTo(form.id)
    }

    @Test
    fun `a new behavior another parent changed after a lost answer is overwritten only by a second save`() = runTest {
        behaviors.behaviors.value = emptyList()
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenAdd)
        viewModel.onAction(BehaviorAction.OnNameChange("Sharing"))
        viewModel.onAction(BehaviorAction.OnPointsChange("5"))
        behaviors.error = DataError.Network.REQUEST_TIMEOUT
        viewModel.onAction(BehaviorAction.SaveBehavior)
        behaviors.error = null
        val changed = BehaviorItem(viewModel.dialog<BehaviorDialogState.Edit>().id, "family1", "Sharing", 9, 1000L)
        behaviors.behaviors.value = listOf(changed)

        viewModel.onAction(BehaviorAction.SaveBehavior)
        val form = viewModel.dialog<BehaviorDialogState.Edit>()
        assertThat(form.saveError.id()).isEqualTo(Res.string.behavior_changed_error)
        assertThat(form.points).isEqualTo("5")
        assertThat(behaviors.behaviors.value).containsExactly(changed)

        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.behaviors.value).containsExactly(changed.copy(points = 5))
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `editing a behavior another parent removed says so and refreshes the list`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenEdit(lying))
        behaviors.error = DataError.Network.NOT_FOUND
        val syncs = behaviors.syncCount
        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.syncCount).isEqualTo(syncs + 1)
        assertThat(viewModel.dialog<BehaviorDialogState.Edit>().saveError.id()).isEqualTo(Res.string.behavior_gone_error)
    }

    @Test
    fun `points typed over another parent's rename need a second save and keep the new name`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenEdit(lying))
        viewModel.onAction(BehaviorAction.OnPointsChange("8"))
        val renamed = lying.copy(name = "Not telling the truth")
        behaviors.behaviors.value = listOf(renamed)

        viewModel.onAction(BehaviorAction.SaveBehavior)

        val form = viewModel.dialog<BehaviorDialogState.Edit>()
        assertThat(form.saveError.id()).isEqualTo(Res.string.behavior_changed_error)
        assertThat(form.stored).isEqualTo(renamed)
        assertThat(form.points).isEqualTo("8")
        assertThat(form.isSaving).isFalse()
        assertThat(behaviors.behaviors.value).containsExactly(renamed)

        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.behaviors.value).containsExactly(renamed.copy(points = -8))
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a name typed over another parent's points takes the new points and sign`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenEdit(lying))
        viewModel.onAction(BehaviorAction.OnNameChange("Honesty"))
        behaviors.behaviors.value = listOf(lying.copy(points = 20))

        viewModel.onAction(BehaviorAction.SaveBehavior)

        val form = viewModel.dialog<BehaviorDialogState.Edit>()
        assertThat(form.name).isEqualTo("Honesty")
        assertThat(form.points).isEqualTo("20")
        assertThat(form.isPositive).isTrue()

        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(behaviors.behaviors.value).containsExactly(lying.copy(name = "Honesty", points = 20))
    }

    @Test
    fun `a refused edit stays refused while the new values cannot be loaded`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenEdit(lying))
        viewModel.onAction(BehaviorAction.OnPointsChange("8"))
        behaviors.behaviors.value = listOf(lying.copy(name = "Fibbing"))
        behaviors.syncError = DataError.Network.NO_INTERNET

        viewModel.onAction(BehaviorAction.SaveBehavior)

        val form = viewModel.dialog<BehaviorDialogState.Edit>()
        assertThat(form.saveError.id()).isEqualTo(Res.string.behavior_save_failed_error)
        assertThat(form.stored).isEqualTo(lying)
        assertThat(behaviors.behaviors.value.single().name).isEqualTo("Fibbing")
    }

    @Test
    fun `an empty list offers to add only once it was loaded`() = runTest {
        behaviors.behaviors.value = emptyList()
        val viewModel = createViewModel()
        behaviors.listStatus.value = ListStatus.NOT_LOADED
        viewModel.onAction(BehaviorAction.ToggleManaging)
        assertThat(viewModel.role.canAddBehavior).isFalse()

        behaviors.listStatus.value = ListStatus.FAILED
        assertThat(viewModel.role.behaviorListStatus).isEqualTo(ListStatus.FAILED)
        assertThat(viewModel.role.canAddBehavior).isFalse()
        val syncs = behaviors.syncCount
        viewModel.onAction(BehaviorAction.ReloadList)
        assertThat(behaviors.syncCount).isEqualTo(syncs + 1)

        behaviors.listStatus.value = ListStatus.LOADED
        assertThat(viewModel.role.canAddBehavior).isTrue()

        behaviors.behaviors.value = listOf(lying)
        assertThat(viewModel.role.canAddBehavior).isTrue()
        viewModel.onAction(BehaviorAction.ToggleManaging)
        assertThat(viewModel.role.canAddBehavior).isFalse()
    }

    @Test
    fun `a sync that stops before the behaviors still loads the list`() = runTest {
        behaviors.listStatus.value = ListStatus.NOT_LOADED
        chores.syncError = DataError.Network.REQUEST_TIMEOUT

        val viewModel = createViewModel()

        assertThat(behaviors.syncCount).isEqualTo(1)
        assertThat(viewModel.role.behaviorListStatus).isEqualTo(ListStatus.LOADED)
    }

    @Test
    fun `a list that fails after a stopped sync can be tried again`() = runTest {
        behaviors.behaviors.value = emptyList()
        behaviors.listStatus.value = ListStatus.NOT_LOADED
        chores.syncError = DataError.Network.REQUEST_TIMEOUT
        behaviors.syncError = DataError.Network.REQUEST_TIMEOUT
        val viewModel = createViewModel()
        assertThat(viewModel.role.behaviorListStatus).isEqualTo(ListStatus.FAILED)

        behaviors.syncError = null
        viewModel.onAction(BehaviorAction.ReloadList)
        assertThat(viewModel.role.behaviorListStatus).isEqualTo(ListStatus.LOADED)
    }

    @Test
    fun `a failed sync does not pull the behaviors twice`() = runTest {
        behaviors.listStatus.value = ListStatus.NOT_LOADED
        behaviors.syncError = DataError.Network.SERVER_ERROR

        createViewModel()

        assertThat(behaviors.syncCount).isEqualTo(1)
    }

    @Test
    fun `saving a new behavior again after another parent removed it says so`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenAdd)
        viewModel.onAction(BehaviorAction.OnNameChange("Sharing"))
        behaviors.error = DataError.Network.NOT_FOUND
        viewModel.onAction(BehaviorAction.SaveBehavior)
        assertThat(viewModel.dialog<BehaviorDialogState.Edit>().saveError.id()).isEqualTo(Res.string.behavior_gone_error)
        assertThat(viewModel.role.behaviorItems).containsExactly(lying)
    }

    @Test
    fun `a behavior is removed after the confirmation`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.OpenRemove(lying))
        behaviors.error = DataError.Network.NO_INTERNET
        viewModel.onAction(BehaviorAction.ConfirmRemove)
        assertThat(viewModel.dialog<BehaviorDialogState.Remove>().saveError.id()).isEqualTo(Res.string.behavior_remove_failed_error)

        behaviors.error = null
        viewModel.onAction(BehaviorAction.ConfirmRemove)
        assertThat(viewModel.role.behaviorItems).isEmpty()
        assertThat(viewModel.role.behaviorDialog).isEqualTo(BehaviorDialogState.Closed)
    }

    @Test
    fun `a refresh keeps the child - the dialog and what was typed`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(BehaviorAction.SelectChild("child2"))
        viewModel.onAction(BehaviorAction.ToggleManaging)
        viewModel.onAction(BehaviorAction.OpenGive(lying))
        viewModel.onAction(BehaviorAction.OnCommentChange("About homework"))
        val before = viewModel.role

        viewModel.onAction(DashboardAction.Refresh)

        assertThat(viewModel.role.behaviorChildId).isEqualTo("child2")
        assertThat(viewModel.role.isManagingBehaviors).isTrue()
        assertThat(viewModel.role.behaviorItems).isEqualTo(before.behaviorItems)
        assertThat(viewModel.dialog<BehaviorDialogState.Give>()).isNotNull().isInstanceOf<BehaviorDialogState.Give>()
        assertThat(viewModel.dialog<BehaviorDialogState.Give>().comment).isEqualTo("About homework")
    }
}
