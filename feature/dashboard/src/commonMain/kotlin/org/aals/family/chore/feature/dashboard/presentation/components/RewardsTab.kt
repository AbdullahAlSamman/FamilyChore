package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.approve
import familychore.core.generated.resources.dashboard_tab_rewards
import familychore.core.generated.resources.decline
import familychore.core.generated.resources.reward_btn_add
import familychore.core.generated.resources.reward_child_balance
import familychore.core.generated.resources.reward_edit_title
import familychore.core.generated.resources.reward_list_empty
import familychore.core.generated.resources.reward_points_missing
import familychore.core.generated.resources.reward_remove_title
import familychore.core.generated.resources.reward_request_title
import familychore.core.generated.resources.reward_requests_empty
import familychore.core.generated.resources.reward_requests_title
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.aals.family.chore.feature.dashboard.presentation.ParentRoleState
import org.aals.family.chore.feature.dashboard.presentation.RewardAction
import org.jetbrains.compose.resources.stringResource

/** Parent: the children's open requests, then the family's rewards. */
@Composable
internal fun RewardsTabContent(
    state: DashboardState.Success<ParentRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    val shared = state.shared
    // Oldest first: who asked first is answered first.
    val openRequests = shared.rewardRequests.filter { it.status == RewardRequestStatus.OPEN }.sortedBy { it.createdAt }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "requests") { SectionTitle(stringResource(Res.string.reward_requests_title)) }
        if (openRequests.isEmpty()) {
            item(key = "no-requests") {
                Text(stringResource(Res.string.reward_requests_empty), style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(openRequests, key = { "request-${it.id}" }) { request ->
            RequestCard(
                request = request,
                child = shared.familyMembers.find { it.id == request.userId },
                enabled = shared.canModify && request.id !in state.role.decidingRequestIds,
                onAction = onAction
            )
        }

        item(key = "rewards") { SectionTitle(stringResource(Res.string.dashboard_tab_rewards)) }
        noRewards(shared, Res.string.reward_list_empty, onAction)
        items(shared.rewards, key = { "reward-${it.id}" }) { ManagedRewardCard(it, shared.canModify, onAction) }
        // Not offered while an unknown list looks empty: the parent would add duplicates.
        if (shared.rewards.isNotEmpty() || shared.rewardListStatus == ListStatus.LOADED) {
            item(key = "add") {
                FilledTonalButton(onClick = { onAction(RewardAction.OpenAdd) }, enabled = shared.canModify) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(stringResource(Res.string.reward_btn_add), modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun RequestCard(request: RewardRequest, child: User?, enabled: Boolean, onAction: (DashboardAction) -> Unit) {
    val missing = request.pointCost - (child?.points ?: 0)
    RewardCard(
        title = stringResource(Res.string.reward_request_title, child?.nickname.orEmpty(), request.rewardTitle),
        pointCost = request.pointCost,
        iconName = request.iconName
    ) {
        if (child != null) {
            Text(stringResource(Res.string.reward_child_balance, child.nickname, child.points), style = MaterialTheme.typography.bodySmall)
        }
        if (missing > 0) PointsMissing(missing)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onAction(RewardAction.Approve(request.id)) }, enabled = enabled && missing <= 0) {
                Text(stringResource(Res.string.approve))
            }
            OutlinedButton(onClick = { onAction(RewardAction.Decline(request.id)) }, enabled = enabled) {
                Text(stringResource(Res.string.decline))
            }
        }
    }
}

@Composable
private fun ManagedRewardCard(reward: Reward, enabled: Boolean, onAction: (DashboardAction) -> Unit) {
    RewardCard(
        title = reward.title,
        pointCost = reward.pointCost,
        iconName = reward.iconName,
        trailing = {
            IconButton(onClick = { onAction(RewardAction.OpenEdit(reward)) }, enabled = enabled) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(Res.string.reward_edit_title))
            }
            IconButton(onClick = { onAction(RewardAction.OpenRemove(reward)) }, enabled = enabled) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.reward_remove_title))
            }
        }
    ) {
        if (reward.description.isNotEmpty()) Text(reward.description, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PointsMissing(points: Int) {
    Text(
        stringResource(Res.string.reward_points_missing, points),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
}
