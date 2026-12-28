package org.aals.family.chore.feature.dashboard.presentation

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.presentation.UiText

/** The Store tab's part of [ChildDashboardViewModel]: asking for a reward and taking a request back. */
internal class ChildStoreHandler(
    private val rewardRepository: RewardRepository,
    private val logger: Logger,
    private val scope: () -> CoroutineScope,
    private val current: () -> DashboardState.Success<ChildRoleState>?,
    private val update: ((ChildRoleState) -> ChildRoleState) -> Unit,
    private val showMessage: suspend (UiText) -> Unit,
    /** Brings the points, rewards and requests up to date after a refusal. */
    private val resync: suspend (familyId: String) -> Unit,
) {
    /** Request ids by reward whose answer was lost: asking again with the same id reserves the points once. */
    private val unansweredIds = mutableMapOf<String, String>()

    fun handle(action: StoreAction) {
        when (action) {
            is StoreAction.AskForReward -> ask(action.rewardId)
            is StoreAction.CancelRequest -> cancel(action.requestId)
        }
    }

    private fun ask(rewardId: String) {
        val success = current() ?: return
        val reward = success.shared.rewards.find { it.id == rewardId } ?: return
        // One at a time: the next one needs the points this one leaves.
        if (success.role.askingRewardId != null || success.shared.availablePoints < reward.pointCost) return
        // Set before the launch, so a double tap asks once.
        update { it.copy(askingRewardId = rewardId) }
        val requestId = unansweredIds[rewardId]?.takeIf { id -> success.shared.rewardRequests.none { it.id == id } } ?: randomUUID()
        scope().launch {
            val result = rewardRepository.requestReward(requestId, reward, success.shared.user.id)
            val isUnanswered = (result as? Result.Error)?.error == RewardRequestError.FAILED
            if (isUnanswered) unansweredIds[rewardId] = requestId else unansweredIds -= rewardId
            update { it.copy(askingRewardId = null) }
            result.onFailure { report("Request for reward $rewardId", it, reward.familyId) }
        }
    }

    private fun cancel(requestId: String) {
        val success = current() ?: return
        val request = success.shared.rewardRequests.find { it.id == requestId } ?: return
        if (requestId in success.role.cancellingRequestIds) return
        update { it.copy(cancellingRequestIds = it.cancellingRequestIds + requestId) }
        scope().launch {
            val result = rewardRepository.cancelRequest(request)
            update { it.copy(cancellingRequestIds = it.cancellingRequestIds - requestId) }
            result.onFailure { report("Cancelling request $requestId", it, request.familyId) }
        }
    }

    private suspend fun report(what: String, error: RewardRequestError, familyId: String) {
        logger.w { "$what failed: $error" }
        showMessage(error.toMessage())
        if (error != RewardRequestError.FAILED) resync(familyId)
    }
}
