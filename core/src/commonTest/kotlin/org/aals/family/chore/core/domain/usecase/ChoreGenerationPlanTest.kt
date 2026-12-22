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
    private val berlin = TimeZone.of("Europe/Berlin")
    private val newYork = TimeZone.of("America/New_York")
    private val tokyo = TimeZone.of("Asia/Tokyo")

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

        assertThat(plan.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-16", "t1_2026-12-17")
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
        // Into and out of the 23h day (March) and the 25h day (October).
        listOf(3 to 28, 3 to 29, 10 to 24, 10 to 25).forEach { (month, day) ->
            val plannedAhead = planChoreGeneration(listOf(template()), millis(2026, month, day, 23, berlin), berlin)
                .newInstances.maxBy { it.dueDate!! }
            val plannedOnTheDay = planChoreGeneration(listOf(template()), millis(2026, month, day + 1, 1, berlin), berlin)
                .newInstances.minBy { it.dueDate!! }

            assertThat(plannedAhead.id).isEqualTo(plannedOnTheDay.id)
        }
    }

    @Test
    fun `moving to another time zone does not repeat the day`() {
        // 2026-12-22 is a Tuesday; the second plan runs on the same calendar day in the other zone.
        listOf(berlin to newYork, newYork to berlin, berlin to tokyo).forEach { (before, after) ->
            val planned = planChoreGeneration(listOf(template()), millis(2026, 12, 22, 9, before), before).newInstances

            val moved = planChoreGeneration(listOf(template()) + planned, millis(2026, 12, 22, 9, after), after)

            assertThat(moved.newInstances).isEmpty()
            assertThat(moved.missed).isEmpty()
        }
    }

    @Test
    fun `moving across midnight plans the new day once and misses only the day that is over`() {
        val planned = planChoreGeneration(listOf(template()), millis(2026, 12, 22, 20, berlin), berlin).newInstances

        // 20:00 in Berlin on the 22nd is 04:00 in Tokyo on the 23rd.
        val east = planChoreGeneration(listOf(template()) + planned, millis(2026, 12, 22, 20, berlin), tokyo)
        assertThat(east.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-24")
        assertThat(east.missed.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-22")

        // 02:00 in Berlin on the 22nd is 20:00 in New York on the 21st: the 22nd is tomorrow and stays open.
        val night = planChoreGeneration(listOf(template()), millis(2026, 12, 22, 2, berlin), berlin).newInstances
        val west = planChoreGeneration(listOf(template()) + night, millis(2026, 12, 22, 2, berlin), newYork)
        assertThat(west.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-21")
        assertThat(west.missed).isEmpty()
    }

    @Test
    fun `an instance with an id from before the calendar date is recognised in its time zone`() {
        val old = millis(2026, 12, 22, 0, berlin)

        val plan = planChoreGeneration(listOf(template(), instance(old, ChoreStatus.PENDING)), millis(2026, 12, 22, 9, berlin), berlin)

        assertThat(plan.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-23")
        assertThat(plan.missed).isEmpty()
    }

    /** Ids planned at noon of the given day for a chore created at noon of [createdOn] (year, month, day). */
    private fun monthlyIdsOn(createdOn: Triple<Int, Int, Int>, year: Int, month: Int, day: Int): List<String> {
        val createdAt = millis(createdOn.first, createdOn.second, createdOn.third, 12, berlin)
        val monthly = template(recurrence = Recurrence.MONTHLY).copy(createdAt = createdAt)
        return planChoreGeneration(listOf(monthly), millis(year, month, day, 12, berlin), berlin).newInstances.map { it.id }
    }

    @Test
    fun `a monthly chore is due on its creation day of each month only`() {
        val created = Triple(2026, 12, 22)

        assertThat(monthlyIdsOn(created, 2026, 12, 22)).containsExactlyInAnyOrder("t1_2026-12-22")
        assertThat(monthlyIdsOn(created, 2026, 12, 23)).isEmpty()
        assertThat(monthlyIdsOn(created, 2027, 1, 20)).isEmpty()
        assertThat(monthlyIdsOn(created, 2027, 1, 21)).containsExactlyInAnyOrder("t1_2027-01-22")
    }

    @Test
    fun `a monthly chore from the 31st is due on the last day of shorter months`() {
        val created = Triple(2027, 1, 31)

        assertThat(monthlyIdsOn(created, 2027, 2, 28)).containsExactlyInAnyOrder("t1_2027-02-28")
        assertThat(monthlyIdsOn(created, 2027, 3, 1)).isEmpty()
        assertThat(monthlyIdsOn(created, 2027, 3, 30)).containsExactlyInAnyOrder("t1_2027-03-31")
        assertThat(monthlyIdsOn(created, 2027, 4, 30)).containsExactlyInAnyOrder("t1_2027-04-30")
        assertThat(monthlyIdsOn(created, 2028, 2, 28)).containsExactlyInAnyOrder("t1_2028-02-29")
    }

    @Test
    fun `the first of a month is planned on the last day of the month before`() {
        assertThat(monthlyIdsOn(Triple(2026, 12, 1), 2026, 12, 31)).containsExactlyInAnyOrder("t1_2027-01-01")
    }

    @Test
    fun `a weekly chore is due on its days and never without one`() {
        // Today is Wednesday (3), tomorrow Thursday (4).
        val onWednesday = planChoreGeneration(listOf(template(recurrence = Recurrence.WEEKLY, activeDays = listOf(3))), now, utc)
        val withoutDay = planChoreGeneration(listOf(template(recurrence = Recurrence.WEEKLY)), now, utc)

        assertThat(onWednesday.newInstances.map { it.id }).containsExactlyInAnyOrder("t1_2026-12-16")
        assertThat(withoutDay.newInstances).isEmpty()
    }
}
