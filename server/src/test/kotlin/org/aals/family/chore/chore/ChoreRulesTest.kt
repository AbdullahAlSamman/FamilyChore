package org.aals.family.chore.chore

import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChoreRulesTest {

    private fun chore(days: List<Int> = emptyList(), start: Int? = null, end: Int? = null) = Chore(
        id = "c", familyId = "f", name = "n", description = null, points = 1,
        status = ChoreStatus.PENDING, assignedTo = "u", createdBy = "p",
        createdAt = 0, updatedAt = 0, activeDays = days,
        activeWindowStart = start, activeWindowEnd = end
    )

    @Test
    fun childCanSubmitButNotSelfApprove() {
        assertTrue(isValidTransition(ChoreStatus.PENDING, ChoreStatus.PENDING_APPROVAL))
        assertFalse(isValidTransition(ChoreStatus.PENDING, ChoreStatus.APPROVED))
    }

    @Test
    fun terminalStatusesCannotChange() {
        assertFalse(isValidTransition(ChoreStatus.APPROVED, ChoreStatus.PENDING))
        assertFalse(isValidTransition(ChoreStatus.REJECTED, ChoreStatus.PENDING_APPROVAL))
    }

    @Test
    fun onlyAnOpenChoreCanBeExcusedAndOnlyByAParent() {
        val from = ChoreStatus.entries.filter { it != ChoreStatus.EXCUSED && isValidTransition(it, ChoreStatus.EXCUSED) }
        assertEquals(listOf(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS), from)
        assertTrue(ChoreStatus.entries.none { isChildTransition(it, ChoreStatus.EXCUSED) })
        assertTrue(ChoreStatus.entries.none { it != ChoreStatus.EXCUSED && isValidTransition(ChoreStatus.EXCUSED, it) })
    }

    @Test
    fun parentCanApproveDeclineOrRejectPendingApproval() {
        assertTrue(isValidTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.APPROVED))
        assertTrue(isValidTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.PENDING))
        assertTrue(isValidTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.REJECTED))
    }

    @Test
    fun onlySubmissionFromOpenStatusIsChildSubmission() {
        assertTrue(isChildSubmission(ChoreStatus.PENDING, ChoreStatus.PENDING_APPROVAL))
        assertFalse(isChildSubmission(ChoreStatus.PENDING_APPROVAL, ChoreStatus.APPROVED))
    }

    /** Monday, 14 December 2026, or a later day of that week. */
    private fun at(hour: Int, day: Int = 14) =
        LocalDateTime.of(2026, 12, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test
    fun serverTimeDecidesWindowAndDays() {
        val c = chore(days = listOf(1), start = 8 * 60, end = 10 * 60)
        assertTrue(isChoreActiveNow(c, at(9), TimeZone.UTC))
        assertFalse(isChoreActiveNow(c, at(11), TimeZone.UTC))
        assertFalse(isChoreActiveNow(c, at(9, day = 15), TimeZone.UTC))
        assertTrue(isChoreActiveNow(chore(), at(11), TimeZone.UTC))
    }

    @Test
    fun serverTimeDecidesWhetherADeclineIsFinal() {
        val submitted = chore(start = 8 * 60, end = 10 * 60).copy(status = ChoreStatus.PENDING_APPROVAL, createdAt = at(7))
        fun judged(requested: ChoreStatus, hour: Int) = judgeByWindow(submitted, requested, at(hour), TimeZone.UTC)

        for (requested in listOf(ChoreStatus.PENDING, ChoreStatus.REJECTED)) {
            assertEquals(ChoreStatus.PENDING, judged(requested, hour = 9))
            assertEquals(ChoreStatus.REJECTED, judged(requested, hour = 11))
        }
        assertEquals(ChoreStatus.APPROVED, judged(ChoreStatus.APPROVED, hour = 11))
        val noWindow = chore().copy(status = ChoreStatus.PENDING_APPROVAL)
        assertEquals(ChoreStatus.PENDING, judgeByWindow(noWindow, ChoreStatus.PENDING, at(11), TimeZone.UTC))
    }

    @Test
    fun anOpenChoreIsMissedOnlyOnceItsWindowIsOver() {
        val open = chore(start = 8 * 60, end = 10 * 60).copy(createdAt = at(7))
        for (decision in listOf(ChoreStatus.REJECTED, ChoreStatus.EXCUSED)) {
            assertNull(judgeByWindow(open, decision, at(9), TimeZone.UTC))
            assertEquals(decision, judgeByWindow(open, decision, at(11), TimeZone.UTC))
        }
        assertEquals(ChoreStatus.IN_PROGRESS, judgeByWindow(open, ChoreStatus.IN_PROGRESS, at(9), TimeZone.UTC))
    }
}

class ChildTransitionTest {
    @Test
    fun `a child starts or submits open work`() {
        assertTrue(isChildTransition(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS))
        assertTrue(isChildTransition(ChoreStatus.PENDING, ChoreStatus.PENDING_APPROVAL))
        assertTrue(isChildTransition(ChoreStatus.IN_PROGRESS, ChoreStatus.COMPLETED))
        assertTrue(isChildTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.PENDING_APPROVAL))
    }

    @Test
    fun `a child never decides or reopens a chore`() {
        assertFalse(isChildTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.APPROVED))
        assertFalse(isChildTransition(ChoreStatus.COMPLETED, ChoreStatus.APPROVED))
        assertFalse(isChildTransition(ChoreStatus.PENDING, ChoreStatus.REJECTED))
        assertFalse(isChildTransition(ChoreStatus.PENDING_APPROVAL, ChoreStatus.PENDING))
        assertFalse(isChildTransition(ChoreStatus.APPROVED, ChoreStatus.APPROVED))
        assertFalse(isChildTransition(ChoreStatus.PENDING, ChoreStatus.PENDING))
    }
}

class ContentTypeTest {
    @kotlin.test.Test
    fun imageExtensionsMapToImageTypes() {
        kotlin.test.assertEquals("image/jpeg", contentTypeFor("a_b.JPG").toString())
        kotlin.test.assertEquals("application/octet-stream", contentTypeFor("evil.html").toString())
        kotlin.test.assertEquals("application/octet-stream", contentTypeFor("noext").toString())
    }
}
