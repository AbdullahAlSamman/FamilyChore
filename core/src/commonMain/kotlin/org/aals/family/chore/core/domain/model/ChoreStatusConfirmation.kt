package org.aals.family.chore.core.domain.model

/**
 * A points entry that depends on a chore status change (approve bonus, reject penalty) is held until the
 * server has confirmed [status] for [choreId] (T51). If the server ends up with another status, or the
 * chore is gone, the entry is cancelled, so no points exist for an approval the server refused.
 */
data class ChoreStatusConfirmation(val choreId: String, val status: ChoreStatus)
