package org.aals.family.chore.feature.dashboard.presentation

import androidx.compose.runtime.Immutable
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreProof
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.usecase.availablePoints
import org.aals.family.chore.core.domain.usecase.paidRequestIds
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute

/** The Add Chore dialog. The form exists only while the dialog is open, so closing it always clears the form. */
sealed interface AddChoreState {
    data object Closed : AddChoreState

    @Immutable
    data class Open(
        val form: AddChoreFormState = AddChoreFormState(),
        val isSaving: Boolean = false,
        val submitError: UiText? = null,
    ) : AddChoreState
}

@Immutable
data class AddChoreFormState(
    val name: String = "",
    val nameError: UiText? = null,
    val points: String = "10",
    val pointsError: UiText? = null,
    val assigneeError: UiText? = null,
    val dueDateError: UiText? = null,
    val timeWindowError: UiText? = null,
    val recurrence: Recurrence = Recurrence.NONE,
    val activeDays: Set<Int> = emptySet(), // ISO: 1=Monday .. 7=Sunday
    val activeDaysError: UiText? = null,
    val dueDate: String = "",
    val activeWindowStart: String = "",
    val activeWindowEnd: String = "",
    val penalty: String = "0",
    val penaltyError: UiText? = null,
    val requiresPhotoProof: Boolean = false,
    val iconName: String? = null,
    val tempImagePath: String? = null,
) {
    /** A penalty is only taken once a time window is over, so only then the form offers it. */
    val hasTimeWindow: Boolean get() = activeWindowStart.isNotBlank() || activeWindowEnd.isNotBlank()

    val hasErrors: Boolean
        get() = listOf(nameError, pointsError, assigneeError, activeDaysError, dueDateError, timeWindowError, penaltyError).any { it != null }
}

@Immutable
data class AddMemberFormState(
    val nickname: String = "",
    val nicknameError: UiText? = null,
    val role: UserRole = UserRole.CHILD,
    val pin: String = "",
    val pinError: UiText? = null,
    val isAdding: Boolean = false,
)

/** State every role needs. Role specific data lives in [ParentRoleState] / [ChildRoleState]. */
@Immutable
data class SharedDashboardData(
    val user: User,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val familyMembers: List<User> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val chores: List<Chore> = emptyList(),
    val pendingCounts: Map<String, Int> = emptyMap(),
    val rewards: List<Reward> = emptyList(),
    /** Newest first; a child's dashboard holds only their own. */
    val rewardRequests: List<RewardRequest> = emptyList(),
    val rewardListStatus: ListStatus = ListStatus.NOT_LOADED,
    val currentTab: DashboardTabRoute,
    val isServerReachable: Boolean = true,
    /** Signed in from saved data; the server has not given a session yet. */
    val isViewOnly: Boolean = false,
    val isOfflineMode: Boolean = false,
    val isRefreshing: Boolean = false,
    val isCameraAvailable: Boolean = false,
    val cameraPermissionRequestCount: Int = 0,
    val showCameraCapture: Boolean = false,
    val choreImages: Map<String, String> = emptyMap(), // choreId -> iconName/path
    val proofViewer: ProofViewerState? = null,
    /** Formatted time of the last successful server sync, shown in the disconnected banner; null if never synced. */
    val lastSyncedLabel: String? = null,
) {
    /**
     * Whether actions that change data are allowed: always in single-device offline mode (Room only),
     * otherwise only with a session on the reachable paired server. See [changesServerData].
     */
    val canModify: Boolean get() = isOfflineMode || (isServerReachable && !isViewOnly)

    /** Multi-device mode without the paired server or a session on it: show the disconnected banner. */
    val isDisconnected: Boolean get() = !canModify

    /** What the signed-in child can still spend: requests reserve their price until the ledger has it. */
    val availablePoints: Int
        get() = availablePoints(transactions.filter { it.userId == user.id }, rewardRequests.filter { it.userId == user.id })

    /** What a parent still has to decide, oldest first: who asked first is answered first. */
    val undecidedRequests: List<RewardRequest>
        get() {
            val paidIds = transactions.paidRequestIds()
            return rewardRequests.filter { it.status == RewardRequestStatus.OPEN && it.id !in paidIds }.sortedBy { it.createdAt }
        }

    /** An invite QR code pairs a device with the server, which single-device mode does not have. */
    val canInvite: Boolean get() = !isOfflineMode
}

/** Photo-proof viewer shared by both roles: pages through every submission of [chore], newest first. */
@Immutable
data class ProofViewerState(
    val chore: Chore,
    val submissions: List<ChoreProof>,
    val selectedIndex: Int = 0,
    val image: ProofImage = ProofImage.Loading,
) {
    val selected: ChoreProof? get() = submissions.getOrNull(selectedIndex)
}

sealed interface ProofImage {
    data object Loading : ProofImage
    class Loaded(val bytes: ByteArray) : ProofImage
    /** No submission, or the download failed. */
    data object Unavailable : ProofImage
}

/** The PIN dialog as one object, so a reload keeps all of it or nothing (#79). */
sealed interface PinDialogState {
    data object Closed : PinDialogState

    @Immutable
    data class Open(
        val target: User,
        val mode: PinDialogMode,
        val draft: String = "",
        val isPinVisible: Boolean = false,
        val error: UiText? = null,
        val isSaving: Boolean = false,
    ) : PinDialogState
}

enum class PinDialogMode {
    /** First PIN of a child: saving also turns on the PIN requirement. */
    SET_UP,
    /** New PIN only; the requirement stays as it is. */
    CHANGE
}

/** Parent only UI state: behavior points, task forms, family management, pictures, proof viewer. */
@Immutable
data class ParentRoleState(
    val selectedAssigneeId: String? = null,
    /** Child of the Behavior tab, apart from [selectedAssigneeId]; null until chosen if there are several. */
    val behaviorChildId: String? = null,
    val behaviorItems: List<BehaviorItem> = emptyList(),
    val behaviorListStatus: ListStatus = ListStatus.NOT_LOADED,
    val isManagingBehaviors: Boolean = false,
    val behaviorDialog: BehaviorDialogState = BehaviorDialogState.Closed,
    val addChore: AddChoreState = AddChoreState.Closed,
    val addMemberForm: AddMemberFormState = AddMemberFormState(),
    val inviteQrContent: String? = null,
    val pinDialog: PinDialogState = PinDialogState.Closed,
    val pictureTarget: User? = null,
    val showPresetPicker: Boolean = false,
    val isSavingPicture: Boolean = false,
    val memberPictures: Map<String, String> = emptyMap(),
    val choreImageTarget: String? = null, // Which chore we are setting an image for
    val showChorePresetPicker: Boolean = false,
    val isSavingChoreImage: Boolean = false,
    /** Chores nobody submitted in time: the parent takes the penalty or excuses the child. */
    val missedChoreIds: Set<String> = emptySet(),
    val rewardDialog: RewardDialogState = RewardDialogState.Closed,
    /** Reward requests whose decision is being saved. */
    val decidingRequestIds: Set<String> = emptySet(),
) {
    /** Not offered for a list that is only empty because it was never pulled: the parent would add duplicates. */
    val canAddBehavior: Boolean
        get() = if (behaviorItems.isEmpty()) behaviorListStatus == ListStatus.LOADED else isManagingBehaviors
}

/** Child only UI state: photo proof capture and upload, and what the Store tab is saving. */
@Immutable
data class ChildRoleState(
    val photoProofChoreId: String? = null, // Which chore we are capturing proof for
    val isUploadingProof: Boolean = false,
    /** The reward being asked for. */
    val askingRewardId: String? = null,
    val cancellingRequestIds: Set<String> = emptySet(),
)

/**
 * One sealed state per screen: [ParentDashboardState] and [ChildDashboardState] bind [R] to a role,
 * so parent-only data cannot exist on the child's state.
 */
sealed interface DashboardState<out R> {
    data object Loading : DashboardState<Nothing>

    @Immutable
    data class Success<R>(val shared: SharedDashboardData, val role: R) : DashboardState<R>

    data class Error(val message: UiText) : DashboardState<Nothing>
}

typealias ParentDashboardState = DashboardState<ParentRoleState>
typealias ChildDashboardState = DashboardState<ChildRoleState>
