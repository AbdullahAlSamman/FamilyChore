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

/** What is left of [balance] after the open ones among [ownRequests], which reserve their price. */
fun availablePoints(balance: Int, ownRequests: List<RewardRequest>): Int =
    balance - ownRequests.filter { it.status == RewardRequestStatus.OPEN }.sumOf { it.pointCost }
