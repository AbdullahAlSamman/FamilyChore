package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import kotlin.test.Test

class ChoreWindowTest {

    private val zone = TimeZone.of("Asia/Riyadh")

    /** Monday 21 December 2026 is day 21. */
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime(2026, 12, day, hour, minute).toInstant(zone).toEpochMilliseconds()

    private fun chore(
        start: Int? = 17 * 60, end: Int? = 18 * 60, due: Long? = at(21, 0), createdAt: Long = at(20, 12),
        status: ChoreStatus = ChoreStatus.PENDING, penalty: Int = 5, recurrence: Recurrence = Recurrence.CUSTOM,
        id: String = "c1", parent: String? = null
    ) = Chore(
        id = id, familyId = "f1", name = "Dishes", description = null, points = 10, status = status, assignedTo = "u1",
        createdBy = "p1", createdAt = createdAt, updatedAt = createdAt, recurrence = recurrence, activeWindowStart = start,
        activeWindowEnd = end, penalty = penalty, dueDate = due, parentChoreId = parent
    )

    private fun Chore.isOver(now: Long) = isWindowOver(now, zone)

    @Test
    fun `a window is over after its end minute on the due day`() {
        assertThat(chore().isOver(at(21, 9))).isFalse()
        assertThat(chore().isOver(at(21, 17, 30))).isFalse()
        assertThat(chore().isOver(at(21, 18, 0))).isFalse()
        assertThat(chore().isOver(at(21, 18, 1))).isTrue()
    }

    @Test
    fun `once the due day has passed the time of day no longer matters`() {
        for (hour in listOf(9, 17, 20)) assertThat(chore().isOver(at(22, hour))).isTrue()
    }

    @Test
    fun `without a due date the first window after the creation counts and stays over`() {
        val chore = chore(due = null, createdAt = at(21, 12))

        assertThat(chore.isOver(at(21, 17, 30))).isFalse()
        for (now in listOf(at(21, 19), at(22, 9), at(22, 17, 30), at(22, 19))) assertThat(chore.isOver(now)).isTrue()
    }

    @Test
    fun `a chore created after the window ended has until the next day's window`() {
        for (due in listOf(null, at(21, 0))) {
            val chore = chore(due = due, createdAt = at(21, 19))

            assertThat(chore.isOver(at(21, 20))).isFalse()
            assertThat(chore.isOver(at(22, 19))).isTrue()
        }
    }

    @Test
    fun `an open end lasts until midnight and a wrapped window until the next day`() {
        assertThat(chore(end = null).isOver(at(21, 23, 59))).isFalse()
        assertThat(chore(end = null).isOver(at(22, 0))).isTrue()
        val night = chore(start = 22 * 60, end = 2 * 60)
        assertThat(night.isOver(at(22, 1))).isFalse()
        assertThat(night.isOver(at(22, 3))).isTrue()
    }

    @Test
    fun `an instance counts from the day in its id`() {
        val instance = chore(id = "t_2026-12-22", parent = "t", due = null, recurrence = Recurrence.DAILY)

        assertThat(instance.isOver(at(22, 9))).isFalse()
        assertThat(instance.isOver(at(23, 9))).isTrue()
    }

    @Test
    fun `a chore without a window is never over`() {
        assertThat(chore(start = null, end = null).isOver(at(30, 12))).isFalse()
    }

    @Test
    fun `only an open chore with a penalty is missed`() {
        val late = at(22, 9)
        val missed = ChoreStatus.entries.filter { chore(status = it).isMissed(late, zone) }

        assertThat(missed).isEqualTo(listOf(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS))
        assertThat(chore(penalty = 0).isMissed(late, zone)).isFalse()
        assertThat(chore(recurrence = Recurrence.DAILY).isMissed(late, zone)).isFalse() // a template
        assertThat(chore().isMissed(at(21, 17), zone)).isFalse()
        assertThat(chore(due = null).isMissed(late, zone)).isTrue() // still missed the next morning
    }

    @Test
    fun `an open chore is missed from the minute after its window`() {
        assertThat(chore().missedFrom(zone)).isEqualTo(at(21, 18, 1))
        assertThat(chore(start = 22 * 60, end = 2 * 60).missedFrom(zone)).isEqualTo(at(22, 2, 1))
        assertThat(chore(due = null, createdAt = at(21, 19)).missedFrom(zone)).isEqualTo(at(22, 18, 1))
    }

    @Test
    fun `a chore that can not be missed has no such moment`() {
        assertThat(chore(status = ChoreStatus.PENDING_APPROVAL).missedFrom(zone)).isNull()
        assertThat(chore(penalty = 0).missedFrom(zone)).isNull()
        assertThat(chore(recurrence = Recurrence.DAILY).missedFrom(zone)).isNull() // a template
        assertThat(chore(start = null, end = null).missedFrom(zone)).isNull()
    }
}
