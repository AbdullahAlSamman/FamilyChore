package org.aals.family.chore.core.domain.util

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * Parse a `yyyy-MM-DD` string to epoch millis at start of given date in [timeZone].
 * Returns null on malformed input.
 */
fun parseDateToEpochMillis(date: String, timeZone: TimeZone = TimeZone.currentSystemDefault()): Long? {
    val parts = date.split("-")
    if (parts.size != 3) return null
    val year = parts[0].toIntOrNull() ?: return null
    val month = parts[1].toIntOrNull() ?: return null
    val day = parts[2].toIntOrNull() ?: return null
    return try {
        LocalDateTime(year, month, day, 0, 0, 0).toInstant(timeZone).toEpochMilliseconds()
    } catch (e: Exception) {
        null
    }
}

/**
 * Format epoch millis to `yyyy-MM-dd` in current system timezone (or optional specified timezone).
 */
fun formatEpochMillisToDate(millis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
    val instant = kotlinx.datetime.Instant.fromEpochMilliseconds(millis)
    val dt = instant.toLocalDateTime(timeZone)
    val year = dt.year
    val month = (dt.month.ordinal + 1).toString().padStart(2, '0')
    val day = dt.dayOfMonth.toString().padStart(2, '0')
    return "$year-$month-$day"
}

/** Today's date in [timeZone] as the Material date picker counts it: midnight of that date in UTC. */
fun todayInDatePicker(nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Long {
    val dt = kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone)
    return LocalDateTime(dt.year, dt.month, dt.dayOfMonth, 0, 0, 0).toInstant(TimeZone.UTC).toEpochMilliseconds()
}

/** The `yyyy-MM-dd` date the user picked; the picker returns UTC midnight, whatever the device time zone. */
fun formatPickedDate(pickedMillis: Long): String = formatEpochMillisToDate(pickedMillis, TimeZone.UTC)

/**
 * Format a sync timestamp for display: `HH:mm` when it is on the same local day as [nowMillis],
 * otherwise `yyyy-MM-dd HH:mm`.
 */
fun formatSyncTime(millis: Long, nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
    val dt = kotlinx.datetime.Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone)
    val time = "${dt.hour.toString().padStart(2, '0')}:${dt.minute.toString().padStart(2, '0')}"
    val sameDay = startOfTodayEpochMillis(millis, timeZone) == startOfTodayEpochMillis(nowMillis, timeZone)
    return if (sameDay) time else "${formatEpochMillisToDate(millis, timeZone)} $time"
}

/**
 * Parse `HH:mm` (e.g. `14:00`) to minutes since midnight.
 * Returns null on malformed input.
 */
fun String.toMinutesOfDay(): Int? {
    if (isBlank()) return null
    val parts = split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
}

/**
 * Parse `HH:mm` string to (hour, minute) pair.
 * Defaults to (12, 0) on empty or invalid input.
 */
fun parseTimeString(timeStr: String): Pair<Int, Int> {
    val mins = timeStr.toMinutesOfDay() ?: return 12 to 0
    return (mins / 60) to (mins % 60)
}

/** Minutes since local midnight for [nowMillis] in [timeZone]. */
fun localMinutesOfDay(nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Int {
    val dt = kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone)
    return dt.hour * 60 + dt.minute
}

/** ISO day of week (1=Monday .. 7=Sunday) for [nowMillis] in [timeZone]. */
fun localIsoDayOfWeek(nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Int =
    kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(timeZone).dayOfWeek.ordinal + 1

/**
 * Returns epoch millis for 00:00:00 of today in the given timezone.
 */
fun startOfTodayEpochMillis(nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Long {
    val instant = kotlinx.datetime.Instant.fromEpochMilliseconds(nowMillis)
    val dt = instant.toLocalDateTime(timeZone)
    return LocalDateTime(dt.year, dt.month, dt.dayOfMonth, 0, 0, 0).toInstant(timeZone).toEpochMilliseconds()
}

/** The next local midnight; not always 24h after today's (daylight saving). */
fun startOfTomorrowEpochMillis(nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Long {
    // 28h past midnight always lands on the next calendar day, also across DST changes.
    val tomorrowSample = startOfTodayEpochMillis(nowMillis, timeZone) + 28 * 3_600_000L
    return startOfTodayEpochMillis(tomorrowSample, timeZone)
}

/**
 * Returns true if the given date string (`yyyy-MM-dd`) represents a date before today.
 */
fun isDateInPast(dateStr: String, nowMillis: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    val dateMillis = parseDateToEpochMillis(dateStr, timeZone) ?: return false
    val todayStartMillis = startOfTodayEpochMillis(nowMillis, timeZone)
    return dateMillis < todayStartMillis
}

/**
 * True when [nowMinutes] (minutes since local midnight) lies inside the window.
 * A null bound is open-ended; a window whose start is after its end wraps past midnight.
 */
fun isWithinActiveWindow(nowMinutes: Int, windowStart: Int?, windowEnd: Int?): Boolean {
    if (windowStart == null && windowEnd == null) return true
    val start = windowStart ?: 0
    val end = windowEnd ?: 1439
    return if (start <= end) {
        nowMinutes in start..end
    } else {
        nowMinutes >= start || nowMinutes <= end
    }
}
