package org.aals.family.chore.chore

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test
    fun clientTimeDecidesWindowAndDays() {
        val c = chore(days = listOf(1), start = 8 * 60, end = 10 * 60)
        assertTrue(isChoreActiveNow(c, 9 * 60, 1))
        assertFalse(isChoreActiveNow(c, 11 * 60, 1))
        assertFalse(isChoreActiveNow(c, 9 * 60, 2))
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
