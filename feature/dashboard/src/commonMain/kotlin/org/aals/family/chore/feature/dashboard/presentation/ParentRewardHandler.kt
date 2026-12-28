package org.aals.family.chore.feature.dashboard.presentation

import co.touchlab.kermit.Logger
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.reward_changed_error
import familychore.core.generated.resources.reward_gone_error
import familychore.core.generated.resources.reward_remove_failed_error
import familychore.core.generated.resources.reward_save_failed_error
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.validation.RewardValidator
import org.aals.family.chore.core.presentation.UiText
import org.aals.family.chore.core.presentation.toUiText

/** The Rewards tab's part of [ParentDashboardViewModel]: the family's rewards and the children's requests. */
internal class ParentRewardHandler(
    private val rewardRepository: RewardRepository,
    private val timeProvider: TimeProvider,
    private val logger: Logger,
    private val scope: () -> CoroutineScope,
    private val current: () -> DashboardState.Success<ParentRoleState>?,
    private val update: ((ParentRoleState) -> ParentRoleState) -> Unit,
    private val showMessage: suspend (UiText) -> Unit,
    /** Brings the points and requests up to date after a refusal. */
    private val resync: suspend (familyId: String) -> Unit,
) {
    fun handle(action: RewardAction) {
        when (action) {
            RewardAction.DismissDialog -> update {
                if (it.rewardDialog.isSaving) it else it.copy(rewardDialog = RewardDialogState.Closed)
            }
            RewardAction.OpenAdd -> open(RewardDialogState.Edit(id = randomUUID()))
            is RewardAction.OpenEdit -> open(RewardDialogState.Edit(id = action.reward.id, stored = action.reward))
            is RewardAction.OpenRemove -> open(RewardDialogState.Remove(action.reward))
            is RewardAction.OnTitleChange -> changeForm {
                it.copy(title = action.title, titleError = RewardValidator.validateTitle(action.title)?.toUiText())
            }
            is RewardAction.OnDescriptionChange -> changeForm {
                it.copy(
                    description = action.description,
                    descriptionError = RewardValidator.validateDescription(action.description)?.toUiText()
                )
            }
            is RewardAction.OnPointCostChange -> changeForm {
                it.copy(pointCost = action.pointCost, pointCostError = RewardValidator.validatePointCost(action.pointCost)?.toUiText())
            }
            RewardAction.OpenPicturePicker -> changeForm { it.copy(isChoosingPicture = true) }
            RewardAction.ClosePicturePicker -> changeForm { it.copy(isChoosingPicture = false) }
            is RewardAction.SelectPicture -> changeForm {
                it.copy(iconName = action.preset?.let { preset -> "bundled:$preset" }, isChoosingPicture = false)
            }
            RewardAction.SaveReward -> saveReward()
            RewardAction.ConfirmRemove -> removeReward()
            is RewardAction.Approve -> decide(action.requestId, rewardRepository::approveRequest)
            is RewardAction.Decline -> decide(action.requestId, rewardRepository::declineRequest)
        }
    }

    private fun open(dialog: RewardDialogState) = update {
        if (it.rewardDialog is RewardDialogState.Closed) it.copy(rewardDialog = dialog) else it
    }

    private fun changeForm(change: (RewardDialogState.Edit) -> RewardDialogState.Edit) = update {
        val form = it.rewardDialog as? RewardDialogState.Edit
        if (form == null || form.isSaving) it else it.copy(rewardDialog = change(form).copy(saveError = null))
    }

    private fun saveReward() {
        val success = current() ?: return
        val open = success.role.rewardDialog as? RewardDialogState.Edit ?: return
        if (open.isSaving) return
        val form = open.copy(
            titleError = RewardValidator.validateTitle(open.title)?.toUiText(),
            descriptionError = RewardValidator.validateDescription(open.description)?.toUiText(),
            pointCostError = RewardValidator.validatePointCost(open.pointCost)?.toUiText(),
            saveError = null
        )
        val pointCost = form.pointCost.trim().toIntOrNull()
        if (form.hasErrors || pointCost == null) {
            update { it.copy(rewardDialog = form) }
            return
        }
        val reward = Reward(
            id = form.id,
            familyId = success.shared.user.familyId,
            title = form.title.trim(),
            description = form.description.trim(),
            pointCost = pointCost,
            iconName = form.iconName,
            createdAt = form.stored?.createdAt ?: timeProvider.now()
        )
        // Set before the launch, so a double tap saves once.
        update { it.copy(rewardDialog = form.copy(isSaving = true)) }
        scope().launch {
            val seen = form.stored
            val result = if (seen == null) rewardRepository.addReward(reward) else rewardRepository.updateReward(reward, seen)
            result
                .onSuccess { update { it.copy(rewardDialog = RewardDialogState.Closed) } }
                .onFailure { error ->
                    logger.e { "Reward ${reward.id} not saved: $error" }
                    val failed = when (error) {
                        DataError.Network.CONFLICT -> showOtherChange(form, reward.familyId)
                        DataError.Network.NOT_FOUND -> form.copy(saveError = UiText.StringResource(Res.string.reward_gone_error))
                        else -> form.copy(saveError = UiText.StringResource(Res.string.reward_save_failed_error))
                    }
                    update { it.copy(rewardDialog = failed) }
                    if (error == DataError.Network.NOT_FOUND) rewardRepository.syncRewards(reward.familyId)
                }
        }
    }

    /** The form over the values another parent saved meanwhile. What was typed stays, so saving again is a choice. */
    private suspend fun showOtherChange(form: RewardDialogState.Edit, familyId: String): RewardDialogState.Edit {
        if (rewardRepository.syncRewards(familyId) is Result.Error) {
            return form.copy(saveError = UiText.StringResource(Res.string.reward_save_failed_error))
        }
        val saved = rewardRepository.getRewards(familyId).first().find { it.id == form.id }
            ?: return form.copy(saveError = UiText.StringResource(Res.string.reward_gone_error))
        val seen = form.stored
        fun <T> ownOr(typed: T, before: T?, now: T): T = if (seen == null || typed != before) typed else now
        return form.copy(
            stored = saved,
            title = ownOr(form.title, seen?.title, saved.title),
            description = ownOr(form.description, seen?.description, saved.description),
            pointCost = ownOr(form.pointCost, seen?.pointCost?.toString(), saved.pointCost.toString()),
            iconName = ownOr(form.iconName, seen?.iconName, saved.iconName),
            saveError = UiText.StringResource(Res.string.reward_changed_error, arrayOf(saved.title, saved.pointCost))
        )
    }

    private fun removeReward() {
        val success = current() ?: return
        val dialog = success.role.rewardDialog as? RewardDialogState.Remove ?: return
        if (dialog.isSaving) return
        update { it.copy(rewardDialog = dialog.copy(isSaving = true, saveError = null)) }
        scope().launch {
            rewardRepository.removeReward(success.shared.user.familyId, dialog.reward.id)
                .onSuccess { update { it.copy(rewardDialog = RewardDialogState.Closed) } }
                .onFailure { error ->
                    logger.e { "Reward ${dialog.reward.id} not removed: $error" }
                    update {
                        it.copy(rewardDialog = dialog.copy(saveError = UiText.StringResource(Res.string.reward_remove_failed_error)))
                    }
                }
        }
    }

    private fun decide(requestId: String, decision: suspend (RewardRequest, String) -> EmptyResult<RewardRequestError>) {
        val success = current() ?: return
        val request = success.shared.rewardRequests.find { it.id == requestId } ?: return
        if (requestId in success.role.decidingRequestIds) return
        update { it.copy(decidingRequestIds = it.decidingRequestIds + requestId) }
        scope().launch {
            val result = decision(request, success.shared.user.id)
            update { it.copy(decidingRequestIds = it.decidingRequestIds - requestId) }
            result.onFailure { error ->
                logger.w { "Request $requestId not decided: $error" }
                showMessage(error.toMessage())
                if (error != RewardRequestError.FAILED) resync(request.familyId)
            }
        }
    }
}
