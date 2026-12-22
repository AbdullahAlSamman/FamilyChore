package org.aals.family.chore.core.domain.usecase

import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.util.localIsoDayOfWeek
import org.aals.family.chore.core.domain.util.startOfTodayEpochMillis
import org.aals.family.chore.core.domain.util.startOfTomorrowEpochMillis

/** Daily chore upkeep: recurring instances to auto-reject and instances to create. */
data class ChoreGenerationPlan(
    /** Open (PENDING/IN_PROGRESS) instances due before today; PENDING_APPROVAL waits for a parent. */
    val missed: List<Chore>,
    /** Today's and tomorrow's instances of active-day templates that do not exist yet. */
    val newInstances: List<Chore>,
)

/**
 * Plans the upkeep for one family's [chores] at [now] in [timeZone]. Pure, so the server job (multi-device)
 * and `ChoreGenerationUseCase` (single-device mode) apply the same rules and instance ids.
 */
fun planChoreGeneration(chores: List<Chore>, now: Long, timeZone: TimeZone): ChoreGenerationPlan {
    val isoDayOfWeek = localIsoDayOfWeek(now, timeZone) // 1=Monday, 7=Sunday
    val tomorrowIsoDayOfWeek = if (isoDayOfWeek == 7) 1 else isoDayOfWeek + 1
    val startOfDayMillis = startOfTodayEpochMillis(now, timeZone)
    val startOfTomorrowMillis = startOfTomorrowEpochMillis(now, timeZone)

    val templates = chores.filter {
        it.parentChoreId == null && it.recurrence != Recurrence.NONE && it.recurrence != Recurrence.CUSTOM
    }
    val instances = chores.filter { it.parentChoreId != null }

    val missed = instances.filter {
        (it.status == ChoreStatus.PENDING || it.status == ChoreStatus.IN_PROGRESS) && (it.dueDate ?: 0L) < startOfDayMillis
    }

    val newInstances = templates.flatMap { template ->
        listOf(startOfDayMillis to isoDayOfWeek, startOfTomorrowMillis to tomorrowIsoDayOfWeek)
            .filter { (dueDate, isoDay) ->
                (template.activeDays.isEmpty() || isoDay in template.activeDays) &&
                    instances.none { it.parentChoreId == template.id && it.dueDate == dueDate }
            }
            .map { (dueDate, _) ->
                template.copy(
                    id = "${template.id}_$dueDate",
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
