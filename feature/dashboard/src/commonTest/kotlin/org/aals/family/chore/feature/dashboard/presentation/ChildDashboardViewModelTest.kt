package org.aals.family.chore.feature.dashboard.presentation

import app.cash.turbine.test
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.chore_update_not_on_server
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import familychore.core.generated.resources.chore_submit_outside_window
import familychore.core.generated.resources.proof_too_large import familychore.core.generated.resources.proof_upload_failed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ChoreProof
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.usecase.ObserveConnectivityUseCase
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.usecase.FilterChoresForUserUseCase
import org.aals.family.chore.feature.dashboard.domain.usecase.PendingCountsUseCase
import org.aals.family.chore.feature.dashboard.presentation.navigation.BehaviorRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTodayRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.HistoryRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentRewardsRoute
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChildDashboardViewModelTest {

    private val rewardRepository = FakeRewardRepository()

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var authRepository: FakeAuthRepository
    private lateinit var transactionRepository: FakeTransactionRepository
    private lateinit var choreRepository: FakeChoreRepository
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var timeProvider: FakeTimeProvider
    private lateinit var observeConnectivityUseCase: ObserveConnectivityUseCase
    private lateinit var connectivityRepository: FakeConnectivityRepository

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = FakeAuthRepository()
        transactionRepository = FakeTransactionRepository()
        choreRepository = FakeChoreRepository()
        tokenStorage = FakeTokenStorage()
        timeProvider = FakeTimeProvider()
        connectivityRepository = FakeConnectivityRepository()
        observeConnectivityUseCase = ObserveConnectivityUseCase(tokenStorage, connectivityRepository)
        authRepository.currentUser = User("child2", "family1", "Bob", UserRole.CHILD, 50)
        authRepository.familyMembers.addAll(
            listOf(
                User("parent1", "family1", "Parent", UserRole.PARENT),
                User("child2", "family1", "Bob", UserRole.CHILD, 50)
            )
        )
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = ChildDashboardViewModel(
        authRepository = authRepository,
        transactionRepository = transactionRepository,
        choreRepository = choreRepository,
        rewardRepository = rewardRepository,
        observeConnectivityUseCase = observeConnectivityUseCase,
        connectivityRepository = connectivityRepository,
        choreGenerationUseCase = ChoreGenerationUseCase(choreRepository, AppPreferencesRepositoryImpl(tokenStorage), timeProvider),
        appPreferences = AppPreferencesRepositoryImpl(tokenStorage),
        hardwareAvailabilityRepository = FakeHardwareAvailabilityRepository(),
        filterChoresForUser = FilterChoresForUserUseCase(),
        pendingCounts = PendingCountsUseCase(),
        syncFamily = syncFamilyUseCase(choreRepository, transactionRepository, FakeBehaviorRepository(), rewardRepository, authRepository, tokenStorage),
        logger = Logger.withTag("ChildDashboardViewModelTest"),
        timeProvider = timeProvider
    )

    private fun chore(id: String, status: ChoreStatus, assignedTo: String = "child2") = Chore(
        id = id, familyId = "family1", name = "Chore $id", description = null, points = 10,
        status = status, assignedTo = assignedTo, createdBy = "parent1", createdAt = 1000L, updatedAt = 1000L
    )

    @Test
    fun `loads child dashboard on the today tab with a clean child role state`() = runTest {
        val viewModel = createViewModel()

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.user.role).isEqualTo(UserRole.CHILD)
        assertThat(state.shared.currentTab).isEqualTo(ChildTodayRoute)
        assertThat(state.role).isEqualTo(ChildRoleState())
    }

    @Test
    fun `ChangeTab accepts child tabs and rejects parent tabs`() = runTest {
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.ChangeTab(BehaviorRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.currentTab).isEqualTo(ChildTodayRoute)

        viewModel.onAction(DashboardAction.ChangeTab(HistoryRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.currentTab).isEqualTo(HistoryRoute)

        viewModel.onAction(DashboardAction.ChangeTab(ParentRewardsRoute))
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.currentTab).isEqualTo(HistoryRoute)
    }

    @Test
    fun `CancelCameraCapture clears the shared camera flag and the proof target`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = true))
        val capturing = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(capturing.shared.showCameraCapture).isEqualTo(true)

        viewModel.onAction(DashboardAction.CancelCameraCapture)

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(false)
        assertThat(state.role.photoProofChoreId).isEqualTo(null)
    }

    @Test
    fun `isUploadingProof is true while the proof uploads and false afterwards`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        choreRepository.uploadGate = gate
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1)))

        val uploading = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(uploading.role.isUploadingProof).isEqualTo(true)
        assertThat(uploading.role.photoProofChoreId).isEqualTo("c1")

        gate.complete(Unit)

        val done = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(done.role.isUploadingProof).isEqualTo(false)
        assertThat(done.role.photoProofChoreId).isEqualTo(null)
    }

    @Test
    fun `a failed proof upload is reported and leaves the chore open for a new photo`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        choreRepository.uploadProofResult = Result.Error(DataError.Network.SERVER_ERROR)
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = true))

        viewModel.events.test {
            viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1)))

            val message = (awaitItem() as DashboardEvent.ShowMessage).message as UiText.StringResource
            assertThat(message.id).isEqualTo(Res.string.proof_upload_failed)
        }
        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(false)
        assertThat(state.role).isEqualTo(ChildRoleState())
        assertThat(state.shared.chores.single().status).isEqualTo(ChoreStatus.PENDING)

        // The second try works.
        choreRepository.uploadProofResult = Result.Success("fileId")
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(2)))
        assertThat(choreRepository.chores.value.single().status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
    }

    @Test
    fun `a photo over the size limit of the server says so and leaves the chore open`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        choreRepository.uploadProofResult = Result.Error(DataError.Network.PAYLOAD_TOO_LARGE)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
            viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1)))
            assertThat(awaitItem()).isMessage(Res.string.proof_too_large)
        }
        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.role).isEqualTo(ChildRoleState())
        assertThat(state.shared.chores.single().status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `pending count today counts own pending chores`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING), chore("c2", ChoreStatus.PENDING, "child1"))

        val viewModel = createViewModel()

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.pendingCounts["today"]).isEqualTo(1)
    }

    @Test
    fun `RequestApproval moves own chore to pending approval`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.RequestApproval("c1"))

        assertThat(choreRepository.chores.value.first { it.id == "c1" }.status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
    }

    @Test
    fun `RequestApproval failing on the server shows a message and keeps the chore pending`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        choreRepository.updateStatusError = DataError.Network.NOT_FOUND
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onAction(DashboardAction.RequestApproval("c1"))

            assertThat(awaitItem()).isMessage(Res.string.chore_update_not_on_server)
        }
        assertThat(choreRepository.chores.value.first { it.id == "c1" }.status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `a submission or photo after the window by the server's clock says so and keeps the chore pending`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        choreRepository.updateStatusError = DataError.Network.OUTSIDE_TIME_WINDOW
        choreRepository.uploadProofResult = Result.Error(DataError.Network.OUTSIDE_TIME_WINDOW)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.onAction(DashboardAction.RequestApproval("c1"))
            assertThat(awaitItem()).isMessage(Res.string.chore_submit_outside_window)

            viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
            viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1)))
            assertThat(awaitItem()).isMessage(Res.string.chore_submit_outside_window)
        }
        assertThat(choreRepository.chores.value.single().status).isEqualTo(ChoreStatus.PENDING)
    }

    @Test
    fun `StartPhotoProofCapture requests camera permission for the chore`() = runTest {
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.role.photoProofChoreId).isEqualTo("c1")
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(1)
    }

    @Test
    fun `granted camera permission opens the camera and resets the request count`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = true))

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(true)
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(0)
        assertThat(state.role.photoProofChoreId).isEqualTo("c1")
    }

    @Test
    fun `denied camera permission keeps the camera closed - clears the proof target and resets the request count`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = false))

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.showCameraCapture).isEqualTo(false)
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(0)
        assertThat(state.role.photoProofChoreId).isEqualTo(null)
    }

    @Test
    fun `tapping Add Proof again after a denial requests the permission again`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.OnCameraPermissionResult(granted = false))

        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(1)
        assertThat(state.role.photoProofChoreId).isEqualTo("c1")
    }

    @Test
    fun `double tap on Add Proof asks for the camera permission once and keeps the first chore`() = runTest {
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c2"))

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(1)
        assertThat(state.role.photoProofChoreId).isEqualTo("c1")
    }

    @Test
    fun `CancelCameraCapture resets the camera permission request count`() = runTest {
        val viewModel = createViewModel()
        viewModel.onAction(DashboardAction.StartPhotoProofCapture("c1"))

        viewModel.onAction(DashboardAction.CancelCameraCapture)

        val state = viewModel.state.value as DashboardState.Success<ChildRoleState>
        assertThat(state.shared.cameraPermissionRequestCount).isEqualTo(0)
    }

    @Test
    fun `OnPhotoProofCaptured uploads proof and requests approval`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING))
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.OnPhotoProofCaptured("c1", byteArrayOf(1, 2)))

        assertThat(choreRepository.chores.value.first { it.id == "c1" }.status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).role.photoProofChoreId).isEqualTo(null)
    }

    @Test
    fun `parent-only actions are ignored by the child dashboard`() = runTest {
        timeProvider.staticTime = 1000L
        choreRepository.chores.value = listOf(chore("c1", ChoreStatus.PENDING_APPROVAL))
        val viewModel = createViewModel()

        viewModel.onAction(BehaviorAction.OpenGive(BehaviorItem("b1", "family1", "Kindness", 5, 1L)))
        viewModel.onAction(BehaviorAction.ConfirmGive)
        viewModel.onAction(BehaviorAction.SaveBehavior)
        viewModel.onAction(DashboardAction.ApproveChore("c1"))

        assertThat(transactionRepository.addedTransactions.size).isEqualTo(0)
        assertThat(choreRepository.chores.value.first { it.id == "c1" }.status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
    }

    @Test
    fun `signed-in parent on the child dashboard emits RoleMismatch`() = runTest {
        authRepository.currentUser = User("parent1", "family1", "Parent", UserRole.PARENT)

        val viewModel = createViewModel()

        viewModel.events.test {
            assertThat(awaitItem()).isEqualTo(DashboardEvent.RoleMismatch(UserRole.PARENT))
        }
        assertThat(viewModel.state.value is DashboardState.Success).isEqualTo(false)
    }

    private fun choreWithHistory() = chore("c1", ChoreStatus.PENDING).copy(
        requiresPhotoProof = true,
        proofs = listOf(
            ChoreProof(fileId = "family1/c1/old.jpg", uploadedAt = 100L, outcome = ProofOutcome.DECLINED),
            ChoreProof(fileId = "family1/c1/new.jpg", uploadedAt = 200L, outcome = ProofOutcome.DECLINED),
        )
    )

    @Test
    fun `child can open proof history newest first and page to older submissions`() = runTest {
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.ViewPhotoProof(choreWithHistory()))
        var viewer = (viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.proofViewer!!
        assertThat(viewer.submissions.map { it.fileId }).isEqualTo(listOf("family1/c1/new.jpg", "family1/c1/old.jpg"))
        assertThat(viewer.selectedIndex).isEqualTo(0)
        assertThat(viewer.image is ProofImage.Loaded).isEqualTo(true)

        viewModel.onAction(DashboardAction.SelectProof(1))
        viewer = (viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.proofViewer!!
        assertThat(viewer.selectedIndex).isEqualTo(1)
        assertThat(choreRepository.downloadedProofs).isEqualTo(listOf("family1/c1/new.jpg", "family1/c1/old.jpg"))

        viewModel.onAction(DashboardAction.SelectProof(5)) // out of range: ignored
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.proofViewer!!.selectedIndex).isEqualTo(1)

        viewModel.onAction(DashboardAction.DismissPhotoProofViewer)
        assertThat((viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.proofViewer).isEqualTo(null)
    }

    @Test
    fun `failed proof download shows the unavailable state`() = runTest {
        choreRepository.failingProofs += "family1/c1/new.jpg"
        val viewModel = createViewModel()

        viewModel.onAction(DashboardAction.ViewPhotoProof(choreWithHistory()))

        val viewer = (viewModel.state.value as DashboardState.Success<ChildRoleState>).shared.proofViewer!!
        assertThat(viewer.image).isEqualTo(ProofImage.Unavailable)
    }
}
