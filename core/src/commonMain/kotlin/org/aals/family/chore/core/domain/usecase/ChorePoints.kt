package org.aals.family.chore.core.domain.usecase

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType

/**
 * Ledger entry of a decision, shared by server and app. The id is the chore's, so a chore never gets two entries.
 * The note is only the chore's name; History builds the sentence in the reader's language.
 */
fun chorePointsTransaction(chore: Chore, newStatus: ChoreStatus, actorId: String, now: Long): Transaction? {
    if (actorId == SYSTEM_ACTOR_ID) return null // no deduction without a parent
    val (amount, type) = when (newStatus) {
        ChoreStatus.APPROVED -> chore.points to TransactionType.BONUS
        ChoreStatus.REJECTED -> -chore.penalty to TransactionType.PENALTY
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
        note = chore.name
    )
}
