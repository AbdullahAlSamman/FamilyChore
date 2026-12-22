package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import kotlin.test.Test

class ChorePointsTest {

    private val chore = Chore(
        id = "c1", familyId = "f1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.PENDING_APPROVAL, assignedTo = "u1", createdBy = "p1",
        createdAt = 1L, updatedAt = 1L, penalty = 4
    )

    @Test
    fun `an approval gives the assignee the chore's points`() {
        assertThat(chorePointsTransaction(chore, ChoreStatus.APPROVED, "p2", 7L)).isEqualTo(
            Transaction("c1", "f1", "u1", "p2", 10, TransactionType.BONUS, 7L, "Dishes")
        )
    }

    @Test
    fun `a rejection by a parent takes the penalty`() {
        assertThat(chorePointsTransaction(chore, ChoreStatus.REJECTED, "p2", 7L)).isEqualTo(
            Transaction("c1", "f1", "u1", "p2", -4, TransactionType.PENALTY, 7L, "Dishes")
        )
    }

    @Test
    fun `an excused chore takes no points`() {
        assertThat(chorePointsTransaction(chore, ChoreStatus.EXCUSED, "p2", 7L)).isNull()
    }

    @Test
    fun `the system's auto-reject takes no points`() {
        assertThat(chorePointsTransaction(chore, ChoreStatus.REJECTED, SYSTEM_ACTOR_ID, 7L)).isNull()
    }

    @Test
    fun `other statuses and a chore without points or penalty give no entry`() {
        listOf(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS, ChoreStatus.PENDING_APPROVAL, ChoreStatus.COMPLETED).forEach {
            assertThat(chorePointsTransaction(chore, it, "p1", 7L)).isNull()
        }
        assertThat(chorePointsTransaction(chore.copy(points = 0), ChoreStatus.APPROVED, "p1", 7L)).isNull()
        assertThat(chorePointsTransaction(chore.copy(penalty = 0), ChoreStatus.REJECTED, "p1", 7L)).isNull()
    }
}
