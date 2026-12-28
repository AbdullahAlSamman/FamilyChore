package org.aals.family.chore.core.domain.usecase

import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.util.randomUUID

private const val GIVE_BACK_SUFFIX = "_back"

/** Not REDEMPTION: a reward may be named like a default behavior. */
private val OLD_BEHAVIOR_TYPES = setOf(TransactionType.BONUS, TransactionType.PENALTY)

/** Ledger entry for a behavior; name and points are copied, so later edits of the list never change it. */
fun behaviorTransaction(item: BehaviorItem, childId: String, parentId: String, comment: String?, now: Long) = Transaction(
    id = randomUUID(),
    familyId = item.familyId,
    userId = childId,
    adminId = parentId,
    amount = item.points,
    type = if (item.points >= 0) TransactionType.BONUS else TransactionType.PENALTY,
    timestamp = now,
    note = item.name,
    behaviorId = item.id,
    comment = comment?.trim()?.ifEmpty { null }
)

/** Entry that gives [deduction]'s points back, or null if it is no behavior deduction. Its id allows it only once. */
fun giveBackTransaction(deduction: Transaction, parentId: String, comment: String?, now: Long): Transaction? {
    if (!deduction.isBehaviorDeduction) return null
    return deduction.copy(
        id = giveBackId(deduction.id),
        adminId = parentId,
        amount = -deduction.amount,
        type = TransactionType.BONUS,
        timestamp = now,
        comment = comment?.trim()?.ifEmpty { null },
        revertsId = deduction.id
    )
}

fun giveBackId(deductionId: String): String = deductionId + GIVE_BACK_SUFFIX

/** Whether this entry gives back exactly [deduction]'s points. */
fun Transaction.givesBack(deduction: Transaction): Boolean =
    deduction.isBehaviorDeduction && revertsId == deduction.id && id == giveBackId(deduction.id) &&
        familyId == deduction.familyId && userId == deduction.userId && behaviorId == deduction.behaviorId &&
        note == deduction.note && amount == -deduction.amount

val Transaction.isBehaviorDeduction: Boolean
    get() = revertsId == null && amount < 0 && isBehaviorEntry

/** Behavior points, including entries from before [Transaction.behaviorId] existed. */
val Transaction.isBehaviorEntry: Boolean
    get() = behaviorId != null || (type in OLD_BEHAVIOR_TYPES && note in BehaviorDefaults.names)
