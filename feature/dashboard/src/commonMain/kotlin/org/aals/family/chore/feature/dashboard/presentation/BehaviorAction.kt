package org.aals.family.chore.feature.dashboard.presentation

import org.aals.family.chore.core.domain.model.BehaviorItem

/** Actions of the parent's Behavior tab. */
sealed interface BehaviorAction : ParentDashboardAction {
    data class SelectChild(val userId: String) : BehaviorAction
    data object ToggleManaging : BehaviorAction
    data object ReloadList : BehaviorAction
    data object DismissDialog : BehaviorAction

    data class OpenGive(val item: BehaviorItem) : BehaviorAction
    data class OpenGiveBack(val deductionId: String) : BehaviorAction
    data class OnCommentChange(val comment: String) : BehaviorAction
    data object ConfirmGive : BehaviorAction
    data object ConfirmGiveBack : BehaviorAction

    data object OpenAdd : BehaviorAction
    data class OpenEdit(val item: BehaviorItem) : BehaviorAction
    data class OpenRemove(val item: BehaviorItem) : BehaviorAction
    data class OnNameChange(val name: String) : BehaviorAction
    data class OnKindChange(val isPositive: Boolean) : BehaviorAction
    data class OnPointsChange(val points: String) : BehaviorAction
    data object SaveBehavior : BehaviorAction
    data object ConfirmRemove : BehaviorAction
}

/** See [DashboardAction.changesServerData]. */
internal val BehaviorAction.changesBehaviorData: Boolean
    get() = when (this) {
        is BehaviorAction.OpenGive,
        is BehaviorAction.OpenGiveBack,
        BehaviorAction.ConfirmGive,
        BehaviorAction.ConfirmGiveBack,
        BehaviorAction.OpenAdd,
        is BehaviorAction.OpenEdit,
        is BehaviorAction.OpenRemove,
        BehaviorAction.SaveBehavior,
        BehaviorAction.ConfirmRemove -> true
        is BehaviorAction.SelectChild,
        BehaviorAction.ToggleManaging,
        BehaviorAction.ReloadList,
        BehaviorAction.DismissDialog,
        is BehaviorAction.OnCommentChange,
        is BehaviorAction.OnNameChange,
        is BehaviorAction.OnKindChange,
        is BehaviorAction.OnPointsChange -> false
    }
