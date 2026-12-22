package org.aals.family.chore.feature.dashboard.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.approve
import familychore.core.generated.resources.cancel
import familychore.core.generated.resources.decline
import familychore.core.generated.resources.no_proof_submitted
import familychore.core.generated.resources.proof_btn_newer
import familychore.core.generated.resources.proof_btn_older
import familychore.core.generated.resources.proof_load_failed
import familychore.core.generated.resources.proof_outcome_approved
import familychore.core.generated.resources.proof_outcome_declined
import familychore.core.generated.resources.proof_outcome_rejected
import familychore.core.generated.resources.proof_outcome_submitted
import familychore.core.generated.resources.proof_submission_counter
import familychore.core.generated.resources.proof_verification_desc
import familychore.core.generated.resources.proof_verification_title
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.feature.dashboard.presentation.DashboardAction
import org.aals.family.chore.feature.dashboard.presentation.ProofImage
import org.aals.family.chore.feature.dashboard.presentation.ProofViewerState
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Shows every photo-proof submission of a chore, newest first, so a parent can compare a new photo with
 * declined ones. [canReview] adds Approve/Decline (parent, chore waiting for review).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProofViewerDialog(
    viewer: ProofViewerState,
    canReview: Boolean,
    onAction: (DashboardAction) -> Unit,
    /** False while the server is disconnected: Approve/Decline are paused. */
    canModify: Boolean = true,
) {
    val dismiss = { onAction(DashboardAction.DismissPhotoProofViewer) }
    Dialog(onDismissRequest = dismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(stringResource(Res.string.proof_verification_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.size(8.dp))
                Text(viewer.chore.name, style = MaterialTheme.typography.bodyLarge)
                if (canReview) {
                    Text(
                        stringResource(Res.string.proof_verification_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.size(16.dp))

                ProofImageBox(viewer)

                viewer.selected?.let { proof ->
                    Spacer(Modifier.size(8.dp))
                    Text(
                        stringResource(Res.string.proof_submission_counter, viewer.submissions.size - viewer.selectedIndex, viewer.submissions.size),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(
                        stringResource(proof.outcome.label()),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (proof.outcome == ProofOutcome.APPROVED) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (viewer.submissions.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Index 0 is the newest submission; the row follows the layout direction (RTL safe).
                        TextButton(
                            enabled = viewer.selectedIndex > 0,
                            onClick = { onAction(DashboardAction.SelectProof(viewer.selectedIndex - 1)) }
                        ) { Text(stringResource(Res.string.proof_btn_newer)) }
                        TextButton(
                            enabled = viewer.selectedIndex < viewer.submissions.lastIndex,
                            onClick = { onAction(DashboardAction.SelectProof(viewer.selectedIndex + 1)) }
                        ) { Text(stringResource(Res.string.proof_btn_older)) }
                    }
                }

                Spacer(Modifier.size(16.dp))
                // One level, so a narrow dialog moves whole buttons to the next line.
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(onClick = dismiss) { Text(stringResource(Res.string.cancel)) }
                    if (canReview) {
                        Button(enabled = canModify, onClick = {
                            onAction(DashboardAction.DeclineChore(viewer.chore.id))
                            dismiss()
                        }) { Text(stringResource(Res.string.decline)) }
                        Button(enabled = canModify, onClick = {
                            onAction(DashboardAction.ApproveChore(viewer.chore.id))
                            dismiss()
                        }) { Text(stringResource(Res.string.approve)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProofImageBox(viewer: ProofViewerState) {
    val boxModifier = Modifier.size(220.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
    when (val image = viewer.image) {
        ProofImage.Loading -> Box(boxModifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is ProofImage.Loaded -> {
            val context = LocalPlatformContext.current
            val request = remember(image.bytes) { ImageRequest.Builder(context).data(image.bytes).build() }
            AsyncImage(
                model = request,
                contentDescription = stringResource(Res.string.proof_verification_title),
                modifier = Modifier.size(220.dp).clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )
        }
        ProofImage.Unavailable -> Box(boxModifier, contentAlignment = Alignment.Center) {
            Text(
                stringResource(if (viewer.submissions.isEmpty()) Res.string.no_proof_submitted else Res.string.proof_load_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun ProofOutcome.label(): StringResource = when (this) {
    ProofOutcome.SUBMITTED -> Res.string.proof_outcome_submitted
    ProofOutcome.APPROVED -> Res.string.proof_outcome_approved
    ProofOutcome.DECLINED -> Res.string.proof_outcome_declined
    ProofOutcome.REJECTED -> Res.string.proof_outcome_rejected
}

/** Parent can approve/decline only while the chore waits for review. */
internal fun ProofViewerState.isReviewable(): Boolean =
    chore.status == ChoreStatus.PENDING_APPROVAL || chore.status == ChoreStatus.COMPLETED
