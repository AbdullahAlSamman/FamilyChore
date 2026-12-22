package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreProof
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.Recurrence
import kotlin.test.Test

class ChoreGenerationPlanTest {

    private val utc = TimeZone.UTC

    // Wednesday 2026-12-16 10:00 UTC.
    private val now = millis(2026, 12, 16, 10, utc)
    private val today = millis(2026, 12, 16, 0, utc)
    private val tomorrow = millis(2026, 12, 17, 0, utc)
    private val yesterday = millis(2026, 12, 15, 0, utc)

    private fun millis(year: Int, month: Int, day: Int, hour: Int, zone: TimeZone) =
        LocalDateTime(year, month, day, hour, 0, 0).toInstant(zone).toEpochMilliseconds()

    private fun template(
        id: String = "t1",
        recurrence: Recurrence = Recurrence.DAILY,
        activeDays: List<Int> = emptyList(),
    ) = Chore(
        id = id, familyId = "f1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.APPROVED, assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L,
        recurrence = recurrence, activeDays = activeDays, proofFileId = "old.jpg",
        proofs = listOf(ChoreProof("old.jpg", uploadedAt = 1L, outcome = ProofOutcome.APPROVED))
    )

    private fun instance(dueDate: Long, status: ChoreStatus, templateId: String = "t1") =
        template(templateId).copy(id = "${templateId}_$dueDate", parentChoreId = templateId, dueDate = dueDate, status = status)

    @Test
    fun `a daily template gets fresh pending instances for today and tomorrow`() {
        val plan = planChoreGeneration(listOf(template()), now, utc)

        assertThat(plan.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_$today", "t1_$tomorrow")
        plan.newInstances.forEach {
            assertThat(it.parentChoreId).isEqualTo("t1")
            assertThat(it.status).isEqualTo(ChoreStatus.PENDING)
            assertThat(it.createdAt).isEqualTo(now)
            assertThat(it.proofFileId).isEqualTo(null)
            assertThat(it.proofs).isEmpty()
        }
        assertThat(plan.newInstances.map { it.dueDate }).containsExactlyInAnyOrder(today, tomorrow)
    }

    @Test
    fun `active days limit the instances to matching days`() {
        // Thursday only: nothing today (Wednesday), one for tomorrow.
        val plan = planChoreGeneration(listOf(template(activeDays = listOf(4))), now, utc)

        assertThat(plan.newInstances.map { it.dueDate }).containsExactlyInAnyOrder(tomorrow)
    }

    @Test
    fun `existing instances are not created again`() {
        val plan = planChoreGeneration(
            listOf(template(), instance(today, ChoreStatus.PENDING), instance(tomorrow, ChoreStatus.PENDING)),
            now,
            utc
        )

        assertThat(plan.newInstances).isEmpty()
    }

    @Test
    fun `one-off and custom chores and instances are not templates`() {
        val plan = planChoreGeneration(
            listOf(
                template(id = "once", recurrence = Recurrence.NONE),
                template(id = "custom", recurrence = Recurrence.CUSTOM),
                instance(today, ChoreStatus.PENDING, templateId = "gone")
            ),
            now,
            utc
        )

        assertThat(plan.newInstances).isEmpty()
    }

    @Test
    fun `open instances due before today are missed and work waiting for review is not`() {
        val pending = instance(yesterday, ChoreStatus.PENDING, templateId = "a")
        val started = instance(yesterday, ChoreStatus.IN_PROGRESS, templateId = "b")
        val waiting = instance(yesterday, ChoreStatus.PENDING_APPROVAL, templateId = "c")
        val done = instance(yesterday, ChoreStatus.COMPLETED, templateId = "d")
        val dueToday = instance(today, ChoreStatus.PENDING, templateId = "e")

        val plan = planChoreGeneration(listOf(pending, started, waiting, done, dueToday), now, utc)

        assertThat(plan.missed.map { it.id }).containsExactlyInAnyOrder(pending.id, started.id)
    }

    @Test
    fun `days are cut at local midnight across a daylight saving change`() {
        val berlin = TimeZone.of("Europe/Berlin")
        // 2026-03-29 has 23 hours in Berlin (clocks go forward at 02:00).
        val beforeChange = millis(2026, 3, 28, 12, berlin)
        val onChange = millis(2026, 3, 29, 12, berlin)

        val dueBefore = planChoreGeneration(listOf(template()), beforeChange, berlin).newInstances.map { it.dueDate }
        val dueOn = planChoreGeneration(listOf(template()), onChange, berlin).newInstances.map { it.dueDate }

        assertThat(dueBefore).containsExactlyInAnyOrder(millis(2026, 3, 28, 0, berlin), millis(2026, 3, 29, 0, berlin))
        assertThat(dueOn).containsExactlyInAnyOrder(millis(2026, 3, 29, 0, berlin), millis(2026, 3, 30, 0, berlin))
    }

    @Test
    fun `tomorrow planned today has the same instance id as today planned tomorrow`() {
        val berlin = TimeZone.of("Europe/Berlin")
        // Into and out of the 23h day (March) and the 25h day (October).
        listOf(3 to 28, 3 to 29, 10 to 24, 10 to 25).forEach { (month, day) ->
            val plannedAhead = planChoreGeneration(listOf(template()), millis(2026, month, day, 23, berlin), berlin)
                .newInstances.maxBy { it.dueDate!! }
            val plannedOnTheDay = planChoreGeneration(listOf(template()), millis(2026, month, day + 1, 1, berlin), berlin)
                .newInstances.minBy { it.dueDate!! }

            assertThat(plannedAhead.id).isEqualTo(plannedOnTheDay.id)
        }
    }
}
