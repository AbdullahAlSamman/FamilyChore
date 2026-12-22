package org.aals.family.chore.core.domain.util

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test

/** The date picker counts days as UTC midnights, wherever the device is. */
class DatePickerDatesTest {

    private val newYork = TimeZone.of("America/New_York")
    private val tokyo = TimeZone.of("Asia/Tokyo")

    private fun millis(day: Int, hour: Int, zone: TimeZone) =
        LocalDateTime(2026, 12, day, hour, 0, 0).toInstant(zone).toEpochMilliseconds()

    @Test
    fun `the picked day is the saved day`() {
        assertThat(formatPickedDate(millis(22, 0, TimeZone.UTC))).isEqualTo("2026-12-22")
    }

    @Test
    fun `today is the local date west of UTC - also when UTC is already on the next day`() {
        val now = millis(22, 21, newYork) // 02:00 UTC on the 23rd

        assertThat(formatPickedDate(todayInDatePicker(now, newYork))).isEqualTo("2026-12-22")
    }

    @Test
    fun `today is the local date east of UTC - also when UTC is still on the day before`() {
        val now = millis(22, 5, tokyo) // 20:00 UTC on the 21st

        assertThat(formatPickedDate(todayInDatePicker(now, tokyo))).isEqualTo("2026-12-22")
    }

    @Test
    fun `picking today is not in the past - yesterday is`() {
        listOf(newYork to 21, tokyo to 5).forEach { (zone, hour) ->
            val now = millis(22, hour, zone)

            assertThat(isDateInPast(formatPickedDate(todayInDatePicker(now, zone)), now, zone)).isFalse()
            assertThat(isDateInPast("2026-12-21", now, zone)).isTrue()
        }
    }

    @Test
    fun `a date is parsed as midnight of the given time zone`() {
        assertThat(parseDateToEpochMillis("2026-12-22", newYork)).isEqualTo(millis(22, 0, newYork))
        assertThat(parseDateToEpochMillis("2026-12-22", tokyo)).isEqualTo(millis(22, 0, tokyo))
    }
}
