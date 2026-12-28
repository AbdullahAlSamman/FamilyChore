package org.aals.family.chore.core.domain.usecase

import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType

/** Ledger entry of an approved request, shared by server and app. Its id is the request's, so points are taken once. */
fun redemptionTransaction(request: RewardRequest, parentId: String, now: Long) = Transaction(
    id = request.id,
    familyId = request.familyId,
    userId = request.userId,
    adminId = parentId,
    amount = -request.pointCost,
    type = TransactionType.REDEMPTION,
    timestamp = now,
    note = request.rewardTitle
)

/** A request in here is approved, also while this device still has it as open. */
fun List<Transaction>.paidRequestIds(): Set<String> = filter { it.type == TransactionType.REDEMPTION }.map { it.id }.toSet()

/** Requests and ledger arrive separately, so an approved price stays reserved until its entry is there. */
fun availablePoints(ownLedger: List<Transaction>, ownRequests: List<RewardRequest>): Int {
    val paidIds = ownLedger.paidRequestIds()
    val reserved = ownRequests.filter { request ->
        when (request.status) {
            RewardRequestStatus.OPEN -> request.id !in paidIds
            // No approval without points: an empty ledger is not loaded yet, and old approvals must not count.
            RewardRequestStatus.APPROVED -> ownLedger.isNotEmpty() && request.id !in paidIds
            RewardRequestStatus.DECLINED, RewardRequestStatus.CANCELLED -> false
        }
    }
    return ownLedger.sumOf { it.amount } - reserved.sumOf { it.pointCost }
}
