package org.aals.family.chore.core.domain.model

/** Holds a points entry (approve bonus, reject penalty) until the server confirms [status] for [choreId]; else cancelled (T51). */
data class ChoreStatusConfirmation(val choreId: String, val status: ChoreStatus)
