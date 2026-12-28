package org.aals.family.chore.feature.dashboard.presentation.components

import org.aals.family.chore.core.domain.model.proofSubmissions
import familychore.core.generated.resources.proof_btn_previous
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.add_proof
import familychore.core.generated.resources.behavior_latest_title
import familychore.core.generated.resources.dashboard_points_label
import familychore.core.generated.resources.dashboard_tab_today
import familychore.core.generated.resources.pts
import familychore.core.generated.resources.pts_count
import familychore.core.generated.resources.submit
import familychore.core.generated.resources.task_today_empty
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.ChildRoleState
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.aals.family.chore.core.domain.usecase.isBehaviorEntry
import org.jetbrains.compose.resources.stringResource

@Composable
fun ChildTodayContent(
    state: DashboardState.Success<ChildRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    val latestBehavior = state.shared.transactions.filter { it.isBehaviorEntry }.take(LATEST_BEHAVIOR_COUNT)
    val givenBack = state.shared.transactions.givenBackIds()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "points") { PointsHeader(state.shared.user.points) }

        if (latestBehavior.isNotEmpty()) {
            item(key = "behavior") { SectionTitle(stringResource(Res.string.behavior_latest_title)) }
            items(latestBehavior, key = { "entry-${it.id}" }) { entry ->
                TransactionItem(entry, state.shared.familyMembers.nameOf(entry.adminId), isGivenBack = entry.id in givenBack)
            }
        }

        item(key = "today") { SectionTitle(stringResource(Res.string.dashboard_tab_today)) }
        if (state.shared.chores.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(Res.string.task_today_empty),
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            items(state.shared.chores, key = { "chore-${it.id}" }) { chore ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        org.aals.family.chore.core.presentation.components.ChoreImage(
                            imagePath = state.shared.choreImages[chore.id] ?: chore.iconName,
                            size = 48.dp,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(chore.name, style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(chore.status.label()), style = MaterialTheme.typography.labelSmall)
                            if (chore.proofSubmissions().isNotEmpty()) {
                                androidx.compose.material3.TextButton(
                                    onClick = { onAction(DashboardAction.ViewPhotoProof(chore)) }
                                ) {
                                    Text(stringResource(Res.string.proof_btn_previous))
                                }
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(stringResource(Res.string.pts_count, chore.points), color = MaterialTheme.colorScheme.primary)
                            if (chore.status == org.aals.family.chore.core.domain.model.ChoreStatus.PENDING ||
                                chore.status == org.aals.family.chore.core.domain.model.ChoreStatus.IN_PROGRESS) {
                                androidx.compose.material3.Button(
                                    enabled = !state.role.isUploadingProof && state.shared.canModify,
                                    onClick = {
                                        if (chore.requiresPhotoProof) {
                                            onAction(DashboardAction.StartPhotoProofCapture(chore.id))
                                        } else {
                                            onAction(DashboardAction.RequestApproval(chore.id))
                                        }
                                    }
                                ) {
                                    if (state.role.isUploadingProof && state.role.photoProofChoreId == chore.id) {
                                        // Upload in flight: show progress instead of the label
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(if (chore.requiresPhotoProof) stringResource(Res.string.add_proof) else stringResource(Res.string.submit))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** History has the rest. */
private const val LATEST_BEHAVIOR_COUNT = 3

@Composable
internal fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun PointsHeader(points: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                stringResource(Res.string.dashboard_points_label),
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                leftToRight("$points"),
                style = MaterialTheme.typography.displayLarge
            )
            Text(
                stringResource(Res.string.pts),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
