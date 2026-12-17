package org.aals.family.chore.core.domain.util

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.datetime.TimeZone
import kotlin.test.Test

class FormatSyncTimeTest {

    // 2026-12-17T14:32:00Z
    private val syncedAt = 1_797_517_920_000L

    @Test
    fun `same day shows only the time`() {
        val laterThatDay = syncedAt + 3 * 60 * 60 * 1000L
        assertThat(formatSyncTime(syncedAt, laterThatDay, TimeZone.UTC)).isEqualTo("14:32")
    }

    @Test
    fun `an earlier day shows date and time`() {
        val nextDay = syncedAt + 24 * 60 * 60 * 1000L
        assertThat(formatSyncTime(syncedAt, nextDay, TimeZone.UTC)).isEqualTo("2026-12-17 14:32")
    }
}
