package org.aals.family.chore.core.domain.model

/** A queued change the server refused for good (T51); the user is told because it is undone on this device. */
sealed interface RefusedChange {
    val familyId: String

    /** A chore created on this device was refused and removed. */
    data class ChoreCreate(override val familyId: String, val choreName: String) : RefusedChange

    /** A status change to a chore was refused; the server's status is kept. */
    data class ChoreStatusChange(override val familyId: String, val choreName: String) : RefusedChange

    /** A points entry (bonus, penalty, chore) was refused and removed. */
    data class PointsEntry(override val familyId: String, val amount: Int) : RefusedChange
}
