package org.aals.family.chore.feature.dashboard.domain.usecase

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import kotlin.test.Test

class PendingCountsUseCaseTest {

    private val useCase = PendingCountsUseCase()
    private val parent = User("p", "f", "Parent", UserRole.PARENT)
    private val alice = User("a", "f", "Alice", UserRole.CHILD)
    private val bob = User("b", "f", "Bob", UserRole.CHILD)

    private fun chore(id: String, assignedTo: String, status: ChoreStatus) = Chore(
        id = id, familyId = "f", name = id, description = null, points = 1, status = status,
        assignedTo = assignedTo, createdBy = "p", createdAt = 0L, updatedAt = 0L
    )

    @Test
    fun `parent gets total tasks and per child approval counts`() {
        val chores = listOf(
            chore("1", "a", ChoreStatus.PENDING_APPROVAL),
            chore("2", "a", ChoreStatus.PENDING_APPROVAL),
            chore("3", "b", ChoreStatus.PENDING),
        )

        val counts = useCase(chores, chores, parent, listOf(parent, alice, bob))

        assertThat(counts).isEqualTo(mapOf("tasks" to 2, "a" to 2))
    }

    @Test
    fun `child gets today count for own pending and in-progress chores`() {
        val chores = listOf(
            chore("1", "a", ChoreStatus.PENDING),
            chore("2", "a", ChoreStatus.IN_PROGRESS),
            chore("3", "a", ChoreStatus.APPROVED),
            chore("4", "b", ChoreStatus.PENDING),
        )

        val counts = useCase(chores, chores, alice, listOf(parent, alice, bob))

        assertThat(counts).isEqualTo(mapOf("today" to 2))
    }

    @Test
    fun `no pending work yields an empty map`() {
        assertThat(useCase(emptyList(), emptyList(), alice, listOf(alice))).isEqualTo(emptyMap())
    }
}
