package org.aals.family.chore.feature.dashboard.domain.usecase

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole

/**
 * Badge counts per tab/member. Parent: `"tasks"` plus one entry per child with chores awaiting approval.
 * Child: `"today"` for own pending or in-progress chores.
 */
class PendingCountsUseCase {
    operator fun invoke(
        rawChores: List<Chore>,
        filteredChores: List<Chore>,
        user: User,
        familyMembers: List<User>
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        if (user.role == UserRole.PARENT) {
            val pendingApproval = rawChores.count { it.status == ChoreStatus.PENDING_APPROVAL }
            if (pendingApproval > 0) counts["tasks"] = pendingApproval
            familyMembers.filter { it.role == UserRole.CHILD }.forEach { child ->
                val childPending = rawChores.count { it.assignedTo == child.id && it.status == ChoreStatus.PENDING_APPROVAL }
                if (childPending > 0) counts[child.id] = childPending
            }
        } else {
            val myPending = filteredChores.count {
                it.assignedTo == user.id && (it.status == ChoreStatus.PENDING || it.status == ChoreStatus.IN_PROGRESS)
            }
            if (myPending > 0) counts["today"] = myPending
        }
        return counts
    }
}
