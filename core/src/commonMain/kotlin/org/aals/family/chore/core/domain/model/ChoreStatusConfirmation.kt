package org.aals.family.chore.core.domain.model

/** Holds a points entry until the server confirms [status] for [choreId]; cancelled otherwise. */
data class ChoreStatusConfirmation(val choreId: String, val status: ChoreStatus)
