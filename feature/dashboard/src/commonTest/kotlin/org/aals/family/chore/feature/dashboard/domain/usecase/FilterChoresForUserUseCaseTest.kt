package org.aals.family.chore.feature.dashboard.domain.usecase

import assertk.assertThat
import assertk.assertions.containsExactly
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
}
