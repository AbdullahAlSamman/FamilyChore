package org.aals.family.chore.feature.dashboard.presentation.components

import assertk.assertThat
import assertk.assertions.containsExactly
import familychore.core.generated.resources.Res
import familychore.core.generated.resources.task_status_approved
import familychore.core.generated.resources.task_status_completed
import familychore.core.generated.resources.task_status_excused
import familychore.core.generated.resources.task_status_in_progress
import familychore.core.generated.resources.task_status_pending
import familychore.core.generated.resources.task_status_pending_approval
import familychore.core.generated.resources.task_status_rejected
import org.aals.family.chore.core.domain.model.ChoreStatus
import kotlin.test.Test

class ChoreStatusTextsTest {

    @Test
    fun `every status has its own translated text`() {
        assertThat(ChoreStatus.entries.map { it to it.label() }).containsExactly(
            ChoreStatus.PENDING to Res.string.task_status_pending,
            ChoreStatus.IN_PROGRESS to Res.string.task_status_in_progress,
            ChoreStatus.COMPLETED to Res.string.task_status_completed,
            ChoreStatus.PENDING_APPROVAL to Res.string.task_status_pending_approval,
            ChoreStatus.APPROVED to Res.string.task_status_approved,
            ChoreStatus.REJECTED to Res.string.task_status_rejected,
            ChoreStatus.EXCUSED to Res.string.task_status_excused,
        )
    }
}
