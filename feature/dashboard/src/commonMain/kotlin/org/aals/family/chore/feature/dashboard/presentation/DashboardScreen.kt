package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.feature.dashboard.presentation.components.ProofViewerDialog
import org.aals.family.chore.feature.dashboard.presentation.components.isReviewable
import androidx.compose.animation.AnimatedContent
import familychore.core.generated.resources.connectivity_btn_retry
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.aals.family.chore.core.presentation.UiText
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.choose_chore_preset
import familychore.core.generated.resources.connectivity_banner_body
import familychore.core.generated.resources.connectivity_banner_last_synced
import familychore.core.generated.resources.error_unknown
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.presentation.ObserveAsEvents
import org.aals.family.chore.core.presentation.components.CameraCaptureView
import org.aals.family.chore.core.presentation.components.CameraFacing
import org.aals.family.chore.core.presentation.permissions.rememberCameraPermissionManager
import org.aals.family.chore.feature.dashboard.presentation.components.BehaviorDialog
import org.aals.family.chore.feature.dashboard.presentation.components.BehaviorTabContent
import org.aals.family.chore.feature.dashboard.presentation.components.ChildTodayContent
import org.aals.family.chore.feature.dashboard.presentation.components.ChildPinSetupDialog
import org.aals.family.chore.feature.dashboard.presentation.components.ChoreImageSourceDialog
import org.aals.family.chore.feature.dashboard.presentation.components.PresetPickerDialog
import org.aals.family.chore.core.presentation.components.ConnectivityBanner
import org.aals.family.chore.feature.dashboard.presentation.components.DashboardBottomBar
import org.aals.family.chore.feature.dashboard.presentation.components.DashboardTopBar
import org.aals.family.chore.feature.dashboard.presentation.components.FamilyManagementContent
import org.aals.family.chore.feature.dashboard.presentation.components.HistoryTabContent
import org.aals.family.chore.feature.dashboard.presentation.components.InviteQrDialog
import org.aals.family.chore.feature.dashboard.presentation.components.ParentOverviewContent
import org.aals.family.chore.feature.dashboard.presentation.components.ParentTasksContent
import org.aals.family.chore.feature.dashboard.presentation.components.RewardDialog
import org.aals.family.chore.feature.dashboard.presentation.components.RewardsTabContent
import org.aals.family.chore.feature.dashboard.presentation.components.StoreTabContent
import org.aals.family.chore.feature.dashboard.presentation.navigation.BehaviorRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildRewardsRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTabRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ChildTodayRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.FamilyManagementRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.HistoryRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentOverviewRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentRewardsRoute
import org.aals.family.chore.feature.dashboard.presentation.navigation.ParentTasksRoute
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun ParentDashboardRoot(
    onLogout: (isServerOnline: Boolean, familyId: String?) -> Unit,
    onSignInAgain: (familyId: String?) -> Unit,
    onNavigateToSettings: () -> Unit,
    onRoleMismatch: (UserRole) -> Unit,
    viewModel: ParentDashboardViewModel = koinViewModel()
) {
    DashboardRoot(viewModel, onLogout, onSignInAgain, onNavigateToSettings, onRoleMismatch) { state, onAction, snackbar ->
        ParentDashboardScreen(state, onAction, snackbar)
    }
}

@Composable
fun ChildDashboardRoot(
    onLogout: (isServerOnline: Boolean, familyId: String?) -> Unit,
    onSignInAgain: (familyId: String?) -> Unit,
    onNavigateToSettings: () -> Unit,
    onRoleMismatch: (UserRole) -> Unit,
    viewModel: ChildDashboardViewModel = koinViewModel()
) {
    DashboardRoot(viewModel, onLogout, onSignInAgain, onNavigateToSettings, onRoleMismatch) { state, onAction, snackbar ->
        ChildDashboardScreen(state, onAction, snackbar)
    }
}

@Composable
private fun <R : Any> DashboardRoot(
    viewModel: BaseDashboardViewModel<R>,
    onLogout: (isServerOnline: Boolean, familyId: String?) -> Unit,
    onSignInAgain: (familyId: String?) -> Unit,
    onNavigateToSettings: () -> Unit,
    onRoleMismatch: (UserRole) -> Unit,
    screen: @Composable (DashboardState<R>, (DashboardAction) -> Unit, SnackbarHostState) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingMessage by remember { mutableStateOf<UiText?>(null) }

    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            is DashboardEvent.Logout -> onLogout(event.isServerOnline, event.familyId)
            is DashboardEvent.SignInAgain -> onSignInAgain(event.familyId)
            DashboardEvent.NavigateToSettings -> onNavigateToSettings()
            is DashboardEvent.ShowMessage -> pendingMessage = event.message
            is DashboardEvent.RoleMismatch -> onRoleMismatch(event.actualRole)
        }
    }

    pendingMessage?.let { msg ->
        val text = msg.asString()
        LaunchedEffect(text) {
            snackbarHostState.showSnackbar(text)
            pendingMessage = null
        }
    }

    screen(state, viewModel::onAction, snackbarHostState)
}

/** Parent dashboard: Overview, Tasks, Behavior, Rewards, Family. */
@Composable
fun ParentDashboardScreen(
    state: ParentDashboardState,
    onAction: (DashboardAction) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    DashboardShell(
        state = state,
        tabs = ParentTabs,
        onAction = onAction,
        snackbarHostState = snackbarHostState,
    ) { success ->
        Box {
            AnimatedContent(targetState = success.shared.currentTab) { tab ->
                when (tab) {
                    ParentOverviewRoute -> ParentOverviewContent(success, onAction)
                    ParentTasksRoute -> ParentTasksContent(success, onAction)
                    BehaviorRoute -> BehaviorTabContent(success, onAction)
                    ParentRewardsRoute -> RewardsTabContent(success, onAction)
                    FamilyManagementRoute -> FamilyManagementContent(success, onAction)
                    // Child tabs never render on the parent dashboard (ChangeTab rejects them).
                    is ChildTabRoute -> Text(stringResource(Res.string.error_unknown))
                }
            }

            success.role.inviteQrContent?.let { content ->
                InviteQrDialog(
                    qrContent = content,
                    onDismiss = { onAction(DashboardAction.DismissInviteQr) }
                )
            }

            BehaviorDialog(success.role.behaviorDialog, canSave = success.shared.canModify, onAction = onAction)
            RewardDialog(success.role.rewardDialog, canSave = success.shared.canModify, onAction = onAction)

            (success.role.pinDialog as? PinDialogState.Open)?.let { dialog ->
                ChildPinSetupDialog(dialog = dialog, onAction = onAction, canSave = success.shared.canModify)
            }

            success.shared.proofViewer?.let { viewer ->
                ProofViewerDialog(
                    viewer = viewer,
                    canReview = viewer.isReviewable(),
                    onAction = onAction,
                    canModify = success.shared.canModify,
                )
            }

            success.role.choreImageTarget?.let { choreId ->
                if (success.role.showChorePresetPicker) {
                    PresetPickerDialog(
                        title = stringResource(Res.string.choose_chore_preset),
                        onPick = { onAction(DashboardAction.SelectChorePreset(choreId, it)) },
                        onDismiss = { onAction(DashboardAction.DismissChorePresetPicker) }
                    )
                } else {
                    ChoreImageSourceDialog(choreId = choreId, onAction = onAction)
                }
            }
        }
    }
}

/** Child dashboard: Today, History, Store. */
@Composable
fun ChildDashboardScreen(
    state: ChildDashboardState,
    onAction: (DashboardAction) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    DashboardShell(
        state = state,
        tabs = ChildTabs,
        onAction = onAction,
        snackbarHostState = snackbarHostState,
    ) { success ->
        Box {
            AnimatedContent(targetState = success.shared.currentTab) { tab ->
                when (tab) {
                    ChildTodayRoute -> ChildTodayContent(success, onAction)
                    HistoryRoute -> HistoryTabContent(success.shared.transactions, success.shared.familyMembers)
                    ChildRewardsRoute -> StoreTabContent(success, onAction)
                    // Parent tabs never render on the child dashboard (ChangeTab rejects them).
                    is ParentTabRoute -> Text(stringResource(Res.string.error_unknown))
                }
            }

            val permissionManager = rememberCameraPermissionManager()
            val permissionRequestCount = success.shared.cameraPermissionRequestCount
            LaunchedEffect(permissionRequestCount) {
                if (permissionRequestCount > 0) {
                    permissionManager.requestPermission { granted ->
                        onAction(DashboardAction.OnCameraPermissionResult(granted))
                    }
                }
            }

            success.shared.proofViewer?.let { viewer ->
                ProofViewerDialog(viewer = viewer, canReview = false, onAction = onAction)
            }

            val proofChoreId = success.role.photoProofChoreId
            if (success.shared.showCameraCapture && proofChoreId != null) {
                CameraCaptureView(
                    initialFacing = CameraFacing.BACK,
                    onImageCaptured = { bytes -> onAction(DashboardAction.OnPhotoProofCaptured(proofChoreId, bytes)) },
                    onCancel = { onAction(DashboardAction.CancelCameraCapture) }
                )
            }
        }
    }
}

private val ParentTabs: List<DashboardTabRoute> = listOf(
    ParentOverviewRoute, ParentTasksRoute, BehaviorRoute, ParentRewardsRoute, FamilyManagementRoute
)
private val ChildTabs: List<DashboardTabRoute> = listOf(ChildTodayRoute, HistoryRoute, ChildRewardsRoute)

/** Scaffold shared by both roles: top bar, connectivity banner, tab bar, loading and error. */
@Composable
private fun <R> DashboardShell(
    state: DashboardState<R>,
    tabs: List<DashboardTabRoute>,
    onAction: (DashboardAction) -> Unit,
    snackbarHostState: SnackbarHostState,
    content: @Composable (DashboardState.Success<R>) -> Unit,
) {
    Scaffold(
        topBar = {
            Column {
                DashboardTopBar(onAction)
                if (state is DashboardState.Success) {
                    DisconnectedBanner(state.shared, onAction)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (state is DashboardState.Success) {
                DashboardBottomBar(
                    tabs = tabs,
                    currentTab = state.shared.currentTab,
                    pendingCounts = state.shared.pendingCounts,
                    onAction = onAction,
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (state) {
                DashboardState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                is DashboardState.Error -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(state.message.asString())
                        Button(onClick = { onAction(DashboardAction.Refresh) }) {
                            Text(stringResource(Res.string.connectivity_btn_retry))
                        }
                    }
                }
                is DashboardState.Success -> content(state)
            }
        }
    }
}

@Preview
@Composable
private fun ParentDashboardScreenPreview() {
    val user = User("1", "family1", "Dad", UserRole.PARENT, 0)
    val members = listOf(
        User("2", "family1", "Alice", UserRole.CHILD, 100),
        User("3", "family1", "Bob", UserRole.CHILD, 50)
    )
    val state = DashboardState.Success(
        shared = SharedDashboardData(user = user, familyMembers = members, currentTab = ParentOverviewRoute),
        role = ParentRoleState(selectedAssigneeId = "2"),
    )
    ParentDashboardScreen(state = state, onAction = {})
}

@Preview
@Composable
private fun ChildDashboardScreenPreview() {
    val user = User("2", "family1", "Alice", UserRole.CHILD, 100)
    val state = DashboardState.Success(
        shared = SharedDashboardData(user = user, currentTab = ChildTodayRoute),
        role = ChildRoleState(),
    )
    ChildDashboardScreen(state = state, onAction = {})
}

/** Disconnected banner for both roles: saved data is shown, changes are paused, last sync time and Retry. */
@Composable
private fun DisconnectedBanner(shared: SharedDashboardData, onAction: (DashboardAction) -> Unit) {
    val pausedHint = stringResource(Res.string.connectivity_banner_body)
    val body = shared.lastSyncedLabel
        ?.let { "$pausedHint\n${stringResource(Res.string.connectivity_banner_last_synced, it)}" }
        ?: pausedHint
    ConnectivityBanner(
        visible = shared.isDisconnected,
        body = body,
        onRetry = { onAction(DashboardAction.RetryConnection) },
    )
}
