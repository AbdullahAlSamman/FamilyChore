package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.feature.dashboard.presentation.navigation.DashboardTabRoute

sealed interface DashboardAction {
    data object Refresh : DashboardAction
    data object Logout : DashboardAction
    /** Disconnected banner: check the server health now instead of waiting for the next poll. */
    data object RetryConnection : DashboardAction
    data class ChangeTab(val tab: DashboardTabRoute) : DashboardAction
    data class AwardPoints(val targetUserId: String, val item: BehaviorItem) : ParentDashboardAction
    data class SelectAssignee(val userId: String) : ParentDashboardAction
    data class CreateChore(
        val name: String,
        val points: Int,
        val description: String?,
        val assignedTo: String,
        val recurrence: org.aals.family.chore.core.domain.model.Recurrence = org.aals.family.chore.core.domain.model.Recurrence.NONE,
        val activeDays: List<Int> = emptyList(),
        val activeWindowStart: Int? = null,
        val activeWindowEnd: Int? = null,
        val penalty: Int = 0,
        val requiresPhotoProof: Boolean = false,
        val iconName: String? = null
    ) : ParentDashboardAction

    data class RequestApproval(val choreId: String) : ChildDashboardAction
    data class ApproveChore(val choreId: String, val targetUserId: String) : ParentDashboardAction
    data class DeclineChore(val choreId: String, val targetUserId: String) : ParentDashboardAction

    data class OnChoreNameChange(val name: String) : ParentDashboardAction
    data class OnChorePointsChange(val points: String) : ParentDashboardAction
    data class OnChoreRecurrenceChange(val recurrence: org.aals.family.chore.core.domain.model.Recurrence) : ParentDashboardAction
    data class OnChoreDueDateChange(val date: String) : ParentDashboardAction
    data class OnChoreActiveDayToggle(val dayNumber: Int) : ParentDashboardAction
    data class OnChoreWindowStartChange(val time: String) : ParentDashboardAction
    data class OnChoreWindowEndChange(val time: String) : ParentDashboardAction
    data class OnChorePenaltyChange(val penalty: String) : ParentDashboardAction
    data class OnChoreRequiresPhotoProofToggle(val required: Boolean) : ParentDashboardAction

    // Family Management
    data class OnMemberNicknameChange(val nickname: String) : ParentDashboardAction
    data class ChangeNewMemberRole(val role: UserRole) : ParentDashboardAction
    data class OnNewMemberPinChange(val pin: String) : ParentDashboardAction
    data class AddMember(val nickname: String, val role: UserRole, val pin: String?) : ParentDashboardAction
    data class UpdateUserPinRequirement(val userId: String, val requiresPin: Boolean) : ParentDashboardAction
    data class ChangeMemberPin(val userId: String) : ParentDashboardAction
    data class OnPinSetupDraftChange(val pin: String) : ParentDashboardAction
    data object TogglePinSetupVisibility : ParentDashboardAction
    data class ConfirmChildPinSetup(val userId: String, val pin: String, val enableRequiresPin: Boolean) : ParentDashboardAction
    data object DismissChildPinSetup : ParentDashboardAction
    data class ShowInviteQr(val userId: String? = null) : ParentDashboardAction
    data object DismissInviteQr : ParentDashboardAction

    data class ChangeLanguage(val language: AppLanguage) : DashboardAction
    data object NavigateToSettings : DashboardAction

    // Profile Pictures
    data class ShowPictureSourceDialog(val userId: String) : ParentDashboardAction
    data object DismissPictureSourceDialog : ParentDashboardAction
    data object ShowPresetPicker : ParentDashboardAction
    data object DismissPresetPicker : ParentDashboardAction
    data class SelectPresetAvatar(val userId: String, val preset: String) : ParentDashboardAction
    data class OnPickedImage(val userId: String, val imageBytes: ByteArray) : ParentDashboardAction
    data class OnCameraPermissionResult(val granted: Boolean) : DashboardAction
    data object StartCameraCapture : DashboardAction
    data object CancelCameraCapture : DashboardAction
    
    data class StartPhotoProofCapture(val choreId: String) : ChildDashboardAction
    data class OnPhotoProofCaptured(val choreId: String, val imageBytes: ByteArray) : ChildDashboardAction

    // Chore Images / Infographics
    data class ShowChoreImageSourceDialog(val choreId: String) : ParentDashboardAction
    data object DismissChoreImageSourceDialog : ParentDashboardAction
    data object ShowChorePresetPicker : ParentDashboardAction
    data object DismissChorePresetPicker : ParentDashboardAction
    data class SelectChorePreset(val choreId: String, val preset: String) : ParentDashboardAction
    data class OnChoreImagePicked(val choreId: String, val imageBytes: ByteArray) : ParentDashboardAction
    data class ClearChoreImage(val choreId: String) : ParentDashboardAction

    // Photo Proof Viewing (both roles: a child can look back at declined submissions)
    data class ViewPhotoProof(val chore: org.aals.family.chore.core.domain.model.Chore) : DashboardAction
    data class SelectProof(val index: Int) : DashboardAction
    data object DismissPhotoProofViewer : DashboardAction
}

/** Actions only a parent dashboard handles. A child dashboard ignores them (fail closed). */
sealed interface ParentDashboardAction : DashboardAction

/** Actions only a child dashboard handles. A parent dashboard ignores them. */
sealed interface ChildDashboardAction : DashboardAction

/** Chore id the add-chore form uses for its draft picture; that picture stays local until the chore is created. */
internal const val NEW_CHORE_ID = "NEW_CHORE"

/**
 * True for actions that change family data on the server (or start a flow that ends in such a change).
 * They are paused while the paired server is unreachable in multi-device mode; reading, refreshing, tab
 * switching, language and logout always work. A new action that writes to the server must be listed here.
 */
val DashboardAction.changesServerData: Boolean
    get() = when (this) {
        is DashboardAction.AwardPoints,
        is DashboardAction.CreateChore,
        is DashboardAction.ApproveChore,
        is DashboardAction.DeclineChore,
        is DashboardAction.RequestApproval,
        is DashboardAction.StartPhotoProofCapture,
        is DashboardAction.OnPhotoProofCaptured,
        is DashboardAction.AddMember,
        is DashboardAction.UpdateUserPinRequirement,
        is DashboardAction.ChangeMemberPin,
        is DashboardAction.ConfirmChildPinSetup,
        is DashboardAction.ShowInviteQr,
        is DashboardAction.ShowPictureSourceDialog,
        is DashboardAction.SelectPresetAvatar,
        is DashboardAction.OnPickedImage -> true
        is DashboardAction.ShowChoreImageSourceDialog -> choreId != NEW_CHORE_ID
        is DashboardAction.SelectChorePreset -> choreId != NEW_CHORE_ID
        is DashboardAction.OnChoreImagePicked -> choreId != NEW_CHORE_ID
        is DashboardAction.ClearChoreImage -> choreId != NEW_CHORE_ID
        else -> false
    }
