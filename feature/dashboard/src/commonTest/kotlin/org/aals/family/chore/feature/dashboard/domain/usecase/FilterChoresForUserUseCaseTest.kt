package org.aals.family.chore.feature.dashboard.domain.usecase

import assertk.assertThat
import assertk.assertions.containsExactly
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import kotlin.test.Test

class FilterChoresForUserUseCaseTest {

    private val useCase = FilterChoresForUserUseCase()
    private val now = 1_700_000_000_000L
    private val todayStart = startOfTodayEpochMillis(now)
    private val day = 86_400_000L

    private fun chore(
        id: String,
        parent: String? = null,
        recurrence: Recurrence = Recurrence.NONE,
        due: Long? = null,
        status: ChoreStatus = ChoreStatus.PENDING
    ) = Chore(
        id = id, familyId = "f", name = id, description = null, points = 1, status = status,
        assignedTo = "c", createdBy = "p", createdAt = 0L, updatedAt = 0L,
        recurrence = recurrence, parentChoreId = parent, dueDate = due
    )

    private val child = User("c", "f", "Child", UserRole.CHILD)
    private val parent = User("p", "f", "Parent", UserRole.PARENT)

    @Test
    fun `child sees non-recurring chores due before tomorrow and today's instances only`() {
        val chores = listOf(
            chore("noDue"),
            chore("dueToday", due = todayStart + 1),
            chore("dueTomorrow", due = todayStart + day + 1),
            chore("recurringTemplate", recurrence = Recurrence.DAILY),
            chore("instanceToday", parent = "recurringTemplate", due = todayStart + 10),
            chore("instanceYesterday", parent = "recurringTemplate", due = todayStart - 10),
        )

        val result = useCase(chores, child, now).map { it.id }

        assertThat(result).containsExactly("noDue", "dueToday", "instanceToday")
    }

    @Test
    fun `parent sees templates and only instances awaiting approval`() {
        val chores = listOf(
            chore("template", recurrence = Recurrence.DAILY),
            chore("instancePending", parent = "template", due = todayStart),
            chore("instanceAwaiting", parent = "template", due = todayStart, status = ChoreStatus.PENDING_APPROVAL),
        )

        val result = useCase(chores, parent, now).map { it.id }

        assertThat(result).containsExactly("template", "instanceAwaiting")
    }

    @Test
    fun `today ends at the next local midnight across daylight saving changes`() {
        val berlin = TimeZone.of("Europe/Berlin")
        fun at(month: Int, day: Int, hour: Int) =
            LocalDateTime(2026, month, day, hour, 0, 0).toInstant(berlin).toEpochMilliseconds()

        // 2026-03-29 has 23 hours, 2026-10-25 has 25.
        listOf(3 to 29, 10 to 25).forEach { (month, day) ->
            val chores = listOf(
                chore("today", parent = "t", due = at(month, day, 0)),
                chore("oneOffTonight", due = at(month, day, 23)),
                chore("tomorrow", parent = "t", due = at(month, day + 1, 0)),
            )

            val result = useCase(chores, child, at(month, day, 12), berlin).map { it.id }

            assertThat(result).containsExactly("today", "oneOffTonight")
        }
    }

    @Test
    fun `child still sees today's instance after moving to another time zone`() {
        fun at(day: Int, hour: Int, zone: TimeZone) =
            LocalDateTime(2026, 12, day, hour, 0, 0).toInstant(zone).toEpochMilliseconds()
        val berlin = TimeZone.of("Europe/Berlin")
        val chores = listOf(21, 22, 23).map { chore("t_2026-12-$it", parent = "t", due = at(it, 0, berlin)) }

        listOf("America/New_York", "Asia/Tokyo").map { TimeZone.of(it) }.forEach { zone ->
            val result = useCase(chores, child, at(22, 12, zone), zone).map { it.id }

            assertThat(result).containsExactly("t_2026-12-22")
        }
    }
}
