package org.aals.family.chore.chore

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.util.isWithinActiveWindow
import java.time.LocalDate
import java.time.LocalTime

private val CHILD_SUBMIT_FROM = setOf(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS)

/** True when [newStatus] is a child submitting work for review. */
internal fun isChildSubmission(current: ChoreStatus, newStatus: ChoreStatus): Boolean =
    current in CHILD_SUBMIT_FROM &&
        (newStatus == ChoreStatus.PENDING_APPROVAL || newStatus == ChoreStatus.COMPLETED)

private val CHILD_TARGETS = setOf(ChoreStatus.IN_PROGRESS, ChoreStatus.PENDING_APPROVAL, ChoreStatus.COMPLETED)

/** True when a child may make this change on their own chore: start or submit open work. Deciding is for parents. */
internal fun isChildTransition(current: ChoreStatus, newStatus: ChoreStatus): Boolean =
    current in CHILD_SUBMIT_FROM && newStatus in CHILD_TARGETS ||
        current == newStatus && newStatus in CHILD_TARGETS

/**
 * Legal status transitions. Same-status updates are idempotent no-ops.
 * APPROVED, REJECTED and EXCUSED are terminal.
 */
internal fun isValidTransition(current: ChoreStatus, newStatus: ChoreStatus): Boolean {
    if (current == newStatus) return true
    return when (current) {
        ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS -> newStatus in setOf(
            ChoreStatus.IN_PROGRESS, ChoreStatus.PENDING_APPROVAL, ChoreStatus.COMPLETED, ChoreStatus.REJECTED,
            ChoreStatus.EXCUSED
        )
        ChoreStatus.PENDING_APPROVAL -> newStatus in setOf(
            ChoreStatus.APPROVED, ChoreStatus.REJECTED, ChoreStatus.PENDING
        )
        ChoreStatus.COMPLETED -> newStatus in setOf(ChoreStatus.APPROVED, ChoreStatus.REJECTED)
        ChoreStatus.APPROVED, ChoreStatus.REJECTED, ChoreStatus.EXCUSED -> false
    }
}

/**
 * Checks the chore's active days and time window. The client's local minutes/ISO day are
 * preferred because the window is entered in the family's local time; the server clock is
 * only a fallback.
 */
internal fun isChoreActiveNow(chore: Chore, clientMinutesOfDay: Int?, clientIsoDayOfWeek: Int?): Boolean {
    val minutes = clientMinutesOfDay ?: LocalTime.now().run { hour * 60 + minute }
    val isoDay = clientIsoDayOfWeek ?: LocalDate.now().dayOfWeek.value
    if (chore.activeDays.isNotEmpty() && isoDay !in chore.activeDays) return false
    return isWithinActiveWindow(minutes, chore.activeWindowStart, chore.activeWindowEnd)
}
