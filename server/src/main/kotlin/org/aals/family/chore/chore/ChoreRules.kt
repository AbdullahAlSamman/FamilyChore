package org.aals.family.chore.chore

import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.usecase.isWindowOver
import org.aals.family.chore.core.domain.util.isWithinActiveWindow
import org.aals.family.chore.core.domain.util.localIsoDayOfWeek
import org.aals.family.chore.core.domain.util.localMinutesOfDay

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

/** Checks the chore's active days and time window by the server's clock; family and server share one time zone. */
internal fun isChoreActiveNow(chore: Chore, now: Long, timeZone: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    if (chore.activeDays.isNotEmpty() && localIsoDayOfWeek(now, timeZone) !in chore.activeDays) return false
    return isWithinActiveWindow(localMinutesOfDay(now, timeZone), chore.activeWindowStart, chore.activeWindowEnd)
}

/**
 * What a parent's [requested] status becomes by the server's clock, as the window decides about the penalty.
 * Null while a chore nobody submitted can still be done.
 */
internal fun judgeByWindow(
    chore: Chore,
    requested: ChoreStatus,
    now: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault()
): ChoreStatus? {
    if (chore.activeWindowStart == null && chore.activeWindowEnd == null) return requested
    val isOver = chore.isWindowOver(now, timeZone)
    return when {
        chore.status == ChoreStatus.PENDING_APPROVAL && requested in DECLINED ->
            if (isOver) ChoreStatus.REJECTED else ChoreStatus.PENDING
        chore.status in CHILD_SUBMIT_FROM && requested in MISSED_DECISIONS -> requested.takeIf { isOver }
        else -> requested
    }
}

private val DECLINED = setOf(ChoreStatus.PENDING, ChoreStatus.REJECTED)
private val MISSED_DECISIONS = setOf(ChoreStatus.REJECTED, ChoreStatus.EXCUSED)
