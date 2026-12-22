package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.data.local.ChoreAuditTable
import org.jetbrains.exposed.v1.jdbc.insert
import java.util.UUID

internal enum class ChoreAuditAction { CREATED, STATUS_CHANGED, PROOF_SUBMITTED, ICON_CHANGED }

/** Logs and stores one chore change. Call inside the DB transaction that makes the change. */
internal fun recordChoreAudit(
    logger: Logger,
    familyId: String,
    choreId: String,
    actorId: String,
    action: ChoreAuditAction,
    fromStatus: ChoreStatus? = null,
    toStatus: ChoreStatus? = null,
    detail: String? = null,
) {
    ChoreAuditTable.insert {
        it[id] = UUID.randomUUID().toString()
        it[ChoreAuditTable.familyId] = familyId
        it[ChoreAuditTable.choreId] = choreId
        it[ChoreAuditTable.actorId] = actorId
        it[ChoreAuditTable.action] = action.name
        it[ChoreAuditTable.fromStatus] = fromStatus?.name
        it[ChoreAuditTable.toStatus] = toStatus?.name
        it[ChoreAuditTable.detail] = detail
        it[createdAt] = System.currentTimeMillis()
    }
    logger.i {
        "Chore $choreId (family $familyId) $action by $actorId" +
            (if (toStatus != null) ": ${fromStatus ?: "new"} -> $toStatus" else "") +
            (detail?.let { " ($it)" } ?: "")
    }
}
