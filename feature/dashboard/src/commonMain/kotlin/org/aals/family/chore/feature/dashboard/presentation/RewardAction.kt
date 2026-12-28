package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.core.domain.model.Reward

/** Actions of the parent's Rewards tab. */
sealed interface RewardAction : ParentDashboardAction {
    data object DismissDialog : RewardAction

    data object OpenAdd : RewardAction
    data class OpenEdit(val reward: Reward) : RewardAction
    data class OpenRemove(val reward: Reward) : RewardAction
    data class OnTitleChange(val title: String) : RewardAction
    data class OnDescriptionChange(val description: String) : RewardAction
    data class OnPointCostChange(val pointCost: String) : RewardAction
    data object OpenPicturePicker : RewardAction
    data object ClosePicturePicker : RewardAction

    /** [preset] is a key of the bundled pictures, or null for none. */
    data class SelectPicture(val preset: String?) : RewardAction
    data object SaveReward : RewardAction
    data object ConfirmRemove : RewardAction

    data class Approve(val requestId: String) : RewardAction
    data class Decline(val requestId: String) : RewardAction
}

/** Actions of the child's Store tab. */
sealed interface StoreAction : ChildDashboardAction {
    data class AskForReward(val rewardId: String) : StoreAction
    data class CancelRequest(val requestId: String) : StoreAction
}

/** See [DashboardAction.changesServerData]. */
internal val RewardAction.changesRewardData: Boolean
    get() = when (this) {
        RewardAction.OpenAdd,
        is RewardAction.OpenEdit,
        is RewardAction.OpenRemove,
        RewardAction.SaveReward,
        RewardAction.ConfirmRemove,
        is RewardAction.Approve,
        is RewardAction.Decline -> true
        RewardAction.DismissDialog,
        is RewardAction.OnTitleChange,
        is RewardAction.OnDescriptionChange,
        is RewardAction.OnPointCostChange,
        RewardAction.OpenPicturePicker,
        RewardAction.ClosePicturePicker,
        is RewardAction.SelectPicture -> false
    }

/** See [DashboardAction.changesServerData]. */
internal val StoreAction.changesStoreData: Boolean
    get() = when (this) {
        is StoreAction.AskForReward,
        is StoreAction.CancelRequest -> true
    }
