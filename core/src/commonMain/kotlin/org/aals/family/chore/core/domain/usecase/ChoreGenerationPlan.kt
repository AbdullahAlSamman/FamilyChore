package org.aals.family.chore.core.domain.usecase

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.instanceDate
import org.aals.family.chore.core.domain.model.recurringInstanceId
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import org.aals.family.chore.core.domain.util.startOfTomorrowEpochMillis

/** Daily chore upkeep: recurring instances to auto-reject and instances to create. */
data class ChoreGenerationPlan(
    /** Open (PENDING/IN_PROGRESS) instances due before today; PENDING_APPROVAL waits for a parent. */
    val missed: List<Chore>,
    /** Today's and tomorrow's instances of templates due on that day that do not exist yet. */
    val newInstances: List<Chore>,
)

/**
 * Plans the upkeep for one family's [chores] at [now] in [timeZone]. Pure, so the server job (multi-device)
 * and `ChoreGenerationUseCase` (single-device mode) apply the same rules and instance ids. Compares
 * calendar dates, not midnights, which move with the time zone (#85).
 */
fun planChoreGeneration(chores: List<Chore>, now: Long, timeZone: TimeZone): ChoreGenerationPlan {
    val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(timeZone).date
    val days = listOf(
        today to startOfTodayEpochMillis(now, timeZone),
        today.plus(1, DateTimeUnit.DAY) to startOfTomorrowEpochMillis(now, timeZone),
    )

    val templates = chores.filter {
        it.parentChoreId == null && it.recurrence != Recurrence.NONE && it.recurrence != Recurrence.CUSTOM
    }
    val instances = chores.filter { it.parentChoreId != null }

    val missed = instances.filter { instance ->
        val date = instance.instanceDate(timeZone)
        (instance.status == ChoreStatus.PENDING || instance.status == ChoreStatus.IN_PROGRESS) && (date == null || date < today)
    }

    val existing = instances.map { it.parentChoreId to it.instanceDate(timeZone) }.toSet()
    val newInstances = templates.flatMap { template ->
        days
            .filter { (date, _) ->
                template.isDueOn(date, timeZone) && (template.id to date) !in existing
            }
            .map { (date, dueDate) ->
                template.copy(
                    id = recurringInstanceId(template.id, date),
                    parentChoreId = template.id,
                    status = ChoreStatus.PENDING,
                    dueDate = dueDate,
                    createdAt = now,
                    updatedAt = now,
                    proofFileId = null,
                    proofs = emptyList(),
                )
            }
    }

    return ChoreGenerationPlan(missed, newInstances)
}

/** Weekly chores without a day (possible before #72) are never due. */
private fun Chore.isDueOn(date: LocalDate, timeZone: TimeZone): Boolean = when (recurrence) {
    Recurrence.DAILY -> activeDays.isEmpty() || date.dayOfWeek.isoDayNumber in activeDays
    Recurrence.WEEKLY -> date.dayOfWeek.isoDayNumber in activeDays
    Recurrence.MONTHLY -> {
        val createdOn = Instant.fromEpochMilliseconds(createdAt).toLocalDateTime(timeZone).date
        date.dayOfMonth == minOf(createdOn.dayOfMonth, date.daysInMonth())
    }
    Recurrence.NONE, Recurrence.CUSTOM -> false
}

private fun LocalDate.daysInMonth(): Int {
    val firstDay = LocalDate(year, month, 1)
    return firstDay.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY).dayOfMonth
}
