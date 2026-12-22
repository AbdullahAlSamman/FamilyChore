package org.aals.family.chore.core.domain.usecase

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType

/** Ledger entry of a decision, shared by server and app. The id is the chore's, so a chore never gets two entries. */
fun chorePointsTransaction(chore: Chore, newStatus: ChoreStatus, actorId: String, now: Long): Transaction? {
    if (actorId == SYSTEM_ACTOR_ID) return null // no deduction without a parent
    val (amount, type, note) = when (newStatus) {
        ChoreStatus.APPROVED -> Triple(chore.points, TransactionType.BONUS, "Chore Approved: ${chore.name}")
        ChoreStatus.REJECTED -> Triple(-chore.penalty, TransactionType.PENALTY, "Chore Missed/Declined: ${chore.name}")
        else -> return null
    }
    if (amount == 0) return null
    return Transaction(
        id = chore.id,
        familyId = chore.familyId,
        userId = chore.assignedTo,
        adminId = actorId,
        amount = amount,
        type = type,
        timestamp = now,
        note = note
    )
}
