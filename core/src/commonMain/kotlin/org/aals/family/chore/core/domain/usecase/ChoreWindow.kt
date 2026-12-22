package org.aals.family.chore.core.domain.usecase

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.instanceDate

/**
 * True once the chore's time window has ended on its due day; without one, on the first day with a window left
 * after the chore was created. It never turns false again. False without a window.
 */
fun Chore.isWindowOver(now: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    if (activeWindowStart == null && activeWindowEnd == null) return false
    val createdOn = localDate(createdAt, timeZone)
    val firstDay = if (createdAt < windowEnd(createdOn, timeZone)) createdOn else createdOn.plus(1, DateTimeUnit.DAY)
    val dueDay = instanceDate(timeZone) ?: dueDate?.let { localDate(it, timeZone) } ?: firstDay
    return now >= windowEnd(maxOf(firstDay, dueDay), timeZone)
}

/** True when nothing was submitted before the window ended and a parent can still take the penalty or excuse the child. */
fun Chore.isMissed(now: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    val isTemplate = parentChoreId == null && recurrence != Recurrence.NONE && recurrence != Recurrence.CUSTOM
    val isOpen = status == ChoreStatus.PENDING || status == ChoreStatus.IN_PROGRESS
    return !isTemplate && isOpen && penalty > 0 && isWindowOver(now, timeZone)
}

/** First moment after the window that starts on [day]; the end minute is still inside, and a wrapped window ends the next day. */
private fun Chore.windowEnd(day: LocalDate, timeZone: TimeZone): Long {
    val end = activeWindowEnd ?: LAST_MINUTE
    val endDay = if ((activeWindowStart ?: 0) <= end) day else day.plus(1, DateTimeUnit.DAY)
    return endDay.atTime(end / 60, end % 60).toInstant(timeZone).toEpochMilliseconds() + 60_000L
}

private fun localDate(millis: Long, timeZone: TimeZone): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone).date

private const val LAST_MINUTE = 23 * 60 + 59
