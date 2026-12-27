package org.aals.family.chore.feature.dashboard.presentation.components

import familychore.core.generated.resources.Res
import familychore.core.generated.resources.task_status_approved
import familychore.core.generated.resources.task_status_completed
import familychore.core.generated.resources.task_status_excused
import familychore.core.generated.resources.task_status_in_progress
import familychore.core.generated.resources.task_status_pending
import familychore.core.generated.resources.task_status_pending_approval
import familychore.core.generated.resources.task_status_rejected
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.jetbrains.compose.resources.StringResource

internal fun ChoreStatus.label(): StringResource = when (this) {
    ChoreStatus.PENDING -> Res.string.task_status_pending
    ChoreStatus.IN_PROGRESS -> Res.string.task_status_in_progress
    ChoreStatus.COMPLETED -> Res.string.task_status_completed
    ChoreStatus.PENDING_APPROVAL -> Res.string.task_status_pending_approval
    ChoreStatus.APPROVED -> Res.string.task_status_approved
    ChoreStatus.REJECTED -> Res.string.task_status_rejected
    ChoreStatus.EXCUSED -> Res.string.task_status_excused
}
