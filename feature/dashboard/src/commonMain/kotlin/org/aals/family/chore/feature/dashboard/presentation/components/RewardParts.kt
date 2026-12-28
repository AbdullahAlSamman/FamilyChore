package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.connectivity_btn_retry
import familychore.core.generated.resources.pts_count
import familychore.core.generated.resources.reward_list_failed
import familychore.core.generated.resources.reward_list_not_loaded
import familychore.core.generated.resources.reward_status_approved
import familychore.core.generated.resources.reward_status_cancelled
import familychore.core.generated.resources.reward_status_declined
import familychore.core.generated.resources.reward_status_open
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.presentation.components.ChoreImage
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.SharedDashboardData
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Picture, title and price, used for rewards and requests of both roles; [trailing] and [below] hold what differs. */
@Composable
internal fun RewardCard(
    title: String,
    pointCost: Int,
    iconName: String?,
    trailing: @Composable () -> Unit = {},
    below: @Composable () -> Unit = {}
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ChoreImage(imagePath = iconName, size = 48.dp, modifier = Modifier.padding(end = 12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(Res.string.pts_count, pointCost),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                below()
            }
            trailing()
        }
    }
}

/** Says why there are no rewards; [emptyText] is for a family that has none. */
internal fun LazyListScope.noRewards(shared: SharedDashboardData, emptyText: StringResource, onAction: (DashboardAction) -> Unit) {
    if (shared.rewards.isNotEmpty()) return
    val hasFailed = shared.rewardListStatus == ListStatus.FAILED
    val text = when {
        shared.rewardListStatus == ListStatus.LOADED -> emptyText
        hasFailed || shared.isDisconnected -> Res.string.reward_list_failed
        else -> Res.string.reward_list_not_loaded
    }
    item(key = "no-rewards") {
        Column {
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            if (hasFailed) {
                FilledTonalButton(onClick = { onAction(DashboardAction.ReloadRewards) }, enabled = shared.canModify) {
                    Text(stringResource(Res.string.connectivity_btn_retry))
                }
            }
        }
    }
}

internal fun RewardRequestStatus.label(): StringResource = when (this) {
    RewardRequestStatus.OPEN -> Res.string.reward_status_open
    RewardRequestStatus.APPROVED -> Res.string.reward_status_approved
    RewardRequestStatus.DECLINED -> Res.string.reward_status_declined
    RewardRequestStatus.CANCELLED -> Res.string.reward_status_cancelled
}
