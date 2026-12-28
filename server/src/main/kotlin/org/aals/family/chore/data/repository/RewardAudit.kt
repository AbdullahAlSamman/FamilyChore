package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.data.local.RewardAuditTable
import org.jetbrains.exposed.v1.jdbc.insert
import java.util.UUID

internal enum class RewardAuditAction { CREATED, CHANGED, REMOVED, REQUESTED, APPROVED, DECLINED, CANCELLED }

/** Logs and stores one change of a reward or a request. Call inside the DB transaction that makes the change. */
internal fun recordRewardAudit(
    familyId: String,
    rewardId: String,
    actorId: String,
    action: RewardAuditAction,
    detail: String,
    requestId: String? = null,
) {
    RewardAuditTable.insert {
        it[id] = UUID.randomUUID().toString()
        it[RewardAuditTable.familyId] = familyId
        it[RewardAuditTable.rewardId] = rewardId
        it[RewardAuditTable.requestId] = requestId
        it[RewardAuditTable.actorId] = actorId
        it[RewardAuditTable.action] = action.name
        it[RewardAuditTable.detail] = detail
        it[createdAt] = System.currentTimeMillis()
    }
    val what = if (requestId == null) "Reward $rewardId" else "Request $requestId for reward $rewardId"
    Logger.i { "$what (family $familyId) $action by $actorId: $detail" }
}
