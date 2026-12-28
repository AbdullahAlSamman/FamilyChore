package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.dashboard_tab_rewards
import familychore.core.generated.resources.reward_available_points
import familychore.core.generated.resources.reward_btn_ask
import familychore.core.generated.resources.reward_btn_cancel_request
import familychore.core.generated.resources.reward_my_requests_title
import familychore.core.generated.resources.reward_store_empty
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.feature.dashboard.presentation.ChildRoleState
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.aals.family.chore.feature.dashboard.presentation.StoreAction
import org.jetbrains.compose.resources.stringResource

/** Child: the points, the own requests and the family's rewards. */
@Composable
internal fun StoreTabContent(
    state: DashboardState.Success<ChildRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    val shared = state.shared
    val requests = shared.rewardRequests.shownInStore()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "points") { PointsHeader(shared.user.points) }
        item(key = "available") {
            Text(stringResource(Res.string.reward_available_points, shared.availablePoints), style = MaterialTheme.typography.titleMedium)
        }

        if (requests.isNotEmpty()) {
            item(key = "requests") { SectionTitle(stringResource(Res.string.reward_my_requests_title)) }
            items(requests, key = { "request-${it.id}" }) { request ->
                OwnRequestCard(request, enabled = shared.canModify && request.id !in state.role.cancellingRequestIds, onAction = onAction)
            }
        }

        item(key = "rewards") { SectionTitle(stringResource(Res.string.dashboard_tab_rewards)) }
        noRewards(shared, Res.string.reward_store_empty, onAction)
        items(shared.rewards, key = { "reward-${it.id}" }) { reward ->
            StoreRewardCard(
                reward = reward,
                availablePoints = shared.availablePoints,
                isAsking = state.role.askingRewardId == reward.id,
                enabled = shared.canModify && state.role.askingRewardId == null,
                onAction = onAction
            )
        }
    }
}

/** Every open request and the latest decided ones; what the child took back is not worth showing. */
internal fun List<RewardRequest>.shownInStore(): List<RewardRequest> {
    val (open, closed) = partition { it.status == RewardRequestStatus.OPEN }
    val decided = closed.filter { it.status != RewardRequestStatus.CANCELLED }.sortedByDescending { it.decidedAt }
    return open + decided.take(DECIDED_REQUEST_COUNT)
}

private const val DECIDED_REQUEST_COUNT = 5

@Composable
private fun OwnRequestCard(request: RewardRequest, enabled: Boolean, onAction: (DashboardAction) -> Unit) {
    RewardCard(
        title = request.rewardTitle,
        pointCost = request.pointCost,
        iconName = request.iconName,
        trailing = {
            if (request.status == RewardRequestStatus.OPEN) {
                TextButton(onClick = { onAction(StoreAction.CancelRequest(request.id)) }, enabled = enabled) {
                    Text(stringResource(Res.string.reward_btn_cancel_request))
                }
            }
        }
    ) {
        Text(stringResource(request.status.label()), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun StoreRewardCard(
    reward: Reward,
    availablePoints: Int,
    isAsking: Boolean,
    enabled: Boolean,
    onAction: (DashboardAction) -> Unit
) {
    val missing = reward.pointCost - availablePoints
    RewardCard(
        title = reward.title,
        pointCost = reward.pointCost,
        iconName = reward.iconName,
        trailing = {
            Button(onClick = { onAction(StoreAction.AskForReward(reward.id)) }, enabled = enabled && missing <= 0) {
                if (isAsking) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text(stringResource(Res.string.reward_btn_ask))
            }
        }
    ) {
        if (reward.description.isNotEmpty()) Text(reward.description, style = MaterialTheme.typography.bodyMedium)
        if (missing > 0) PointsMissing(missing)
    }
}
