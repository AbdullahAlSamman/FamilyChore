package org.aals.family.chore.core.domain.model

/**
 * A change saved on this device that the server refused for good (400, 403, 404, 409 or a validation error)
 * when it was sent from the pending-sync queue (T51). The app tells the user, because the change is gone:
 * a refused create or transaction is deleted from this device, a refused status change is replaced by the
 * server's status on the next sync.
 */
sealed interface RefusedChange {
    val familyId: String

    /** A chore created on this device was refused and removed. */
    data class ChoreCreate(override val familyId: String, val choreName: String) : RefusedChange

    /** A status change to a chore was refused; the server's status is kept. */
    data class ChoreStatusChange(override val familyId: String, val choreName: String) : RefusedChange

    /** A points entry (bonus, penalty, chore) was refused and removed. */
    data class PointsEntry(override val familyId: String, val amount: Int) : RefusedChange
}
