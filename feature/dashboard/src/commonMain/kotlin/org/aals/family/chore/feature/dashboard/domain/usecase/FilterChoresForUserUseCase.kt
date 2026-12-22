package org.aals.family.chore.feature.dashboard.domain.usecase

import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import org.aals.family.chore.core.domain.util.startOfTomorrowEpochMillis

/**
 * Chores a user should see now. Children see today's instances and non-recurring chores due before tomorrow;
 * parents see templates plus generated instances awaiting approval.
 */
class FilterChoresForUserUseCase {
    operator fun invoke(
        chores: List<Chore>,
        user: User,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): List<Chore> {
        val todayStart = startOfTodayEpochMillis(nowMillis, timeZone)
        val tomorrowStart = startOfTomorrowEpochMillis(nowMillis, timeZone)

        return if (user.role == UserRole.CHILD) {
            chores.filter { chore ->
                if (chore.parentChoreId == null) {
                    if (chore.recurrence == Recurrence.NONE || chore.recurrence == Recurrence.CUSTOM) {
                        val due = chore.dueDate
                        due == null || due < tomorrowStart
                    } else {
                        false
                    }
                } else {
                    val due = chore.dueDate ?: 0L
                    due >= todayStart && due < tomorrowStart
                }
            }
        } else {
            chores.filter { chore ->
                chore.parentChoreId == null || chore.status == ChoreStatus.PENDING_APPROVAL
            }
        }
    }
}
