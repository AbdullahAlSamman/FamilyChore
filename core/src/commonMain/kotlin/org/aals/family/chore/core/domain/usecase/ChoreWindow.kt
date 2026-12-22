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
fun Chore.isWindowOver(now: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean =
    windowOverFrom(timeZone)?.let { now >= it } ?: false

/** True when nothing was submitted before the window ended and a parent can still take the penalty or excuse the child. */
fun Chore.isMissed(now: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean =
    missedFrom(timeZone)?.let { now >= it } ?: false

/** The moment from which an open chore counts as missed ([isMissed]); null when it never does. */
fun Chore.missedFrom(timeZone: TimeZone = TimeZone.currentSystemDefault()): Long? {
    val isTemplate = parentChoreId == null && recurrence != Recurrence.NONE && recurrence != Recurrence.CUSTOM
    val isOpen = status == ChoreStatus.PENDING || status == ChoreStatus.IN_PROGRESS
    return if (!isTemplate && isOpen && penalty > 0) windowOverFrom(timeZone) else null
}

private fun Chore.windowOverFrom(timeZone: TimeZone): Long? {
    if (activeWindowStart == null && activeWindowEnd == null) return null
    val createdOn = localDate(createdAt, timeZone)
    val firstDay = if (createdAt < windowEnd(createdOn, timeZone)) createdOn else createdOn.plus(1, DateTimeUnit.DAY)
    val dueDay = instanceDate(timeZone) ?: dueDate?.let { localDate(it, timeZone) } ?: firstDay
    return windowEnd(maxOf(firstDay, dueDay), timeZone)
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
