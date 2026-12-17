package org.aals.family.chore.feature.dashboard.presentation.components

import org.aals.family.chore.core.domain.model.proofSubmissions
import familychore.core.generated.resources.proof_btn_previous
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import familychore.core.generated.resources.behavior_award_to
import familychore.core.generated.resources.behavior_helping
import familychore.core.generated.resources.behavior_ignoring
import familychore.core.generated.resources.behavior_politeness
import familychore.core.generated.resources.behavior_rudeness
import familychore.core.generated.resources.behavior_title
import familychore.core.generated.resources.dashboard_points_label
import familychore.core.generated.resources.dashboard_tab_today
import familychore.core.generated.resources.pts
import familychore.core.generated.resources.pts_count
import familychore.core.generated.resources.submit
import familychore.core.generated.resources.task_today_empty
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.ChildRoleState
import org.aals.family.chore.feature.dashboard.presentation.DashboardState
import org.jetbrains.compose.resources.stringResource

@Composable
fun ChildTodayContent(
    state: DashboardState.Success<ChildRoleState>,
    onAction: (DashboardAction) -> Unit
) {
    Column(modifier = Modifier.padding(16.dp)) {
        PointsHeader(state.shared.user.points)
        
        Spacer(modifier = Modifier.size(24.dp))
        
        Text(
            stringResource(Res.string.dashboard_tab_today),
            style = MaterialTheme.typography.titleLarge
        )
        
        Spacer(modifier = Modifier.size(16.dp))
        
        if (state.shared.chores.isEmpty()) {
            Text(
                stringResource(Res.string.task_today_empty),
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.shared.chores) { chore ->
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
                                Text(chore.status.name, style = MaterialTheme.typography.labelSmall)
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
                "$points",
                style = MaterialTheme.typography.displayLarge
            )
            Text(
                stringResource(Res.string.pts),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}
