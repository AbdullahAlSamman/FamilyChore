package org.aals.family.chore.data.repository

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.ChoreProof
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.usecase.chorePointsTransaction
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.aals.family.chore.domain.repository.ChoreIconChange
import org.aals.family.chore.domain.repository.ChoreRepository
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

/** Statuses a submitted proof can be "under review" in. */
private val REVIEWABLE = setOf(ChoreStatus.PENDING_APPROVAL, ChoreStatus.COMPLETED)

/** Statuses where the child (re)does the chore and must take a new live photo. */
private val REDO = setOf(ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS)

class SqlChoreRepository(
    private val logger: Logger = Logger.withTag("SqlChoreRepository")
) : ChoreRepository {

    override suspend fun getChoresByFamily(familyId: String): List<Chore> = dbQuery {
        val proofs = proofsByChore(familyId)
        ChoresTable.selectAll().where { ChoresTable.familyId eq familyId }
            .map { it.toChore(proofs) }
    }

    override suspend fun getChoresByUser(userId: String, familyId: String): List<Chore> = dbQuery {
        val proofs = proofsByChore(familyId)
        ChoresTable.selectAll().where { (ChoresTable.assignedTo eq userId) and (ChoresTable.familyId eq familyId) }
            .map { it.toChore(proofs) }
    }

    override suspend fun getChoreById(choreId: String): Chore? = dbQuery {
        val row = ChoresTable.selectAll().where { ChoresTable.id eq choreId }.singleOrNull() ?: return@dbQuery null
        row.toChore(proofsByChore(row[ChoresTable.familyId], choreId))
    }

    /** One query per family (or chore): proof history grouped by chore id, newest first. */
    private fun proofsByChore(familyId: String, choreId: String? = null): Map<String, List<ChoreProof>> =
        ChoreProofsTable.selectAll()
            .where {
                (ChoreProofsTable.familyId eq familyId) and
                    (if (choreId != null) ChoreProofsTable.choreId eq choreId else Op.TRUE)
            }
            .orderBy(ChoreProofsTable.uploadedAt, SortOrder.DESC)
            .groupBy({ it[ChoreProofsTable.choreId] }) {
                ChoreProof(
                    fileId = it[ChoreProofsTable.fileId],
                    uploadedAt = it[ChoreProofsTable.uploadedAt],
                    outcome = ProofOutcome.valueOf(it[ChoreProofsTable.outcome]),
                    decidedAt = it[ChoreProofsTable.decidedAt]
                )
            }

    override suspend fun createChore(chore: Chore, actorId: String): Chore = dbQuery {
        ChoresTable.insert {
            it[id] = chore.id
            it[familyId] = chore.familyId
            it[name] = chore.name
            it[description] = chore.description
            it[points] = chore.points
            it[status] = chore.status.name
            it[assignedTo] = chore.assignedTo
            it[createdBy] = chore.createdBy
            it[createdAt] = chore.createdAt
            it[updatedAt] = chore.updatedAt
            it[recurrence] = chore.recurrence.name
            it[activeDays] = chore.activeDays.joinToString(",")
            it[activeWindowStart] = chore.activeWindowStart
            it[activeWindowEnd] = chore.activeWindowEnd
            it[penalty] = chore.penalty
            it[requiresPhotoProof] = chore.requiresPhotoProof
            it[iconName] = chore.iconName
            it[parentChoreId] = chore.parentChoreId
            it[dueDate] = chore.dueDate
            it[proofFileId] = chore.proofFileId
        }
        recordChoreAudit(logger, chore.familyId, chore.id, actorId, ChoreAuditAction.CREATED, toStatus = chore.status)
        chore
    }

    override suspend fun updateChoreStatus(
        choreId: String,
        familyId: String,
        newStatus: ChoreStatus,
        actorId: String,
        expectedStatus: ChoreStatus?,
        recordPoints: Boolean
    ): Boolean = dbQuery {
        val current = ChoresTable.selectAll()
            .where { (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) }
            .singleOrNull() ?: return@dbQuery false
        val previousStatus = ChoreStatus.valueOf(current[ChoresTable.status])
        if (expectedStatus != null && previousStatus != expectedStatus) return@dbQuery false
        val currentProof = current[ChoresTable.proofFileId]
        val now = System.currentTimeMillis()

        // Only a real move back from review needs a new live photo. Same-status or forward moves keep the proof.
        val sentBack = previousStatus != newStatus && previousStatus in REVIEWABLE && newStatus in REDO

        val updated = ChoresTable.update({
            (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) and
                (ChoresTable.status eq previousStatus.name)
        }) {
            it[status] = newStatus.name
            if (sentBack) it[proofFileId] = null
            it[updatedAt] = now
        } > 0

        // Same transaction: status, points and audit row are stored together or not at all.
        if (updated && previousStatus != newStatus) {
            // A parent's session also sends a child's submission that was still queued on a shared device.
            val assignee = current[ChoresTable.assignedTo]
            val submittedFor = "on behalf of $assignee".takeIf { newStatus in REVIEWABLE && previousStatus in REDO && actorId != assignee }
            recordChoreAudit(
                logger, familyId, choreId, actorId, ChoreAuditAction.STATUS_CHANGED, previousStatus, newStatus, submittedFor
            )
            chorePointsTransaction(current.toChore(emptyMap()), newStatus, actorId, now)?.let { points ->
                if (!recordPoints) {
                    logger.i { "Points of chore $choreId (family $familyId) left to the older app of $actorId, which posts them" }
                } else if (recordTransaction(points) != AddTransactionResult.Created) {
                    logger.e { "Points of chore $choreId (family $familyId) not recorded: transaction id already in use" }
                }
            }
        }

        // Same transaction: the history row always matches the chore's status.
        val outcome = when {
            !updated || previousStatus == newStatus || currentProof.isNullOrBlank() -> null
            sentBack -> ProofOutcome.DECLINED
            newStatus == ChoreStatus.APPROVED -> ProofOutcome.APPROVED
            newStatus == ChoreStatus.REJECTED -> ProofOutcome.REJECTED
            else -> null
        }
        if (outcome != null) {
            val marked = ChoreProofsTable.update({
                (ChoreProofsTable.familyId eq familyId) and (ChoreProofsTable.choreId eq choreId) and
                    (ChoreProofsTable.fileId eq currentProof!!) and
                    (ChoreProofsTable.outcome eq ProofOutcome.SUBMITTED.name)
            }) {
                it[this.outcome] = outcome.name
                it[decidedAt] = now
                it[decidedBy] = actorId
            }
            logger.i { "Proof $currentProof of chore $choreId (family $familyId) -> $outcome by $actorId (rows: $marked)" }
        }
        updated
    }

    override suspend fun updateChoreIcon(
        choreId: String,
        familyId: String,
        iconName: String,
        actorId: String
    ): ChoreIconChange? = dbQuery {
        val current = ChoresTable.selectAll()
            .where { (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) }
            .singleOrNull() ?: return@dbQuery null
        val previous = current[ChoresTable.iconName]
        ChoresTable.update({ (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) }) {
            it[this.iconName] = iconName
            it[updatedAt] = System.currentTimeMillis()
        }
        recordIconChange(familyId, choreId, actorId, previous, iconName)
        ChoreIconChange(previous, updateInstanceIcons(choreId, familyId, previous, iconName, actorId) + choreId)
    }

    /** Runs inside the template's DB transaction; returns the changed instances. */
    private fun updateInstanceIcons(
        templateId: String,
        familyId: String,
        oldIconName: String?,
        newIconName: String,
        actorId: String
    ): Set<String> {
        val replaceable = ChoresTable.iconName.isNull().let { none ->
            if (oldIconName == null) none else none or (ChoresTable.iconName eq oldIconName)
        }
        val instances = ChoresTable.selectAll()
            .where { (ChoresTable.parentChoreId eq templateId) and (ChoresTable.familyId eq familyId) and replaceable }
            .map { it[ChoresTable.id] to it[ChoresTable.iconName] }
        instances.forEach { (id, previous) ->
            ChoresTable.update({ (ChoresTable.id eq id) and (ChoresTable.familyId eq familyId) }) {
                it[iconName] = newIconName
                it[updatedAt] = System.currentTimeMillis()
            }
            recordIconChange(familyId, id, actorId, previous, newIconName)
        }
        return instances.map { (id, _) -> id }.toSet()
    }

    private fun recordIconChange(familyId: String, choreId: String, actorId: String, previous: String?, current: String) =
        recordChoreAudit(
            logger, familyId, choreId, actorId, ChoreAuditAction.ICON_CHANGED, detail = "${previous ?: "none"} -> $current"
        )

    override suspend fun updateChoreProof(
        choreId: String,
        familyId: String,
        proofFileId: String,
        actorId: String
    ): Boolean = dbQuery {
        val previousStatus = ChoresTable.selectAll()
            .where { (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) }
            .singleOrNull()?.let { ChoreStatus.valueOf(it[ChoresTable.status]) }
        val updated = ChoresTable.update({ 
            (ChoresTable.id eq choreId) and 
            (ChoresTable.familyId eq familyId) and 
            (ChoresTable.status inList listOf(ChoreStatus.PENDING.name, ChoreStatus.IN_PROGRESS.name))
        }) {
            it[status] = ChoreStatus.PENDING_APPROVAL.name
            it[this.proofFileId] = proofFileId
            it[updatedAt] = System.currentTimeMillis()
        } > 0
        if (updated) {
            ChoreProofsTable.insert {
                it[id] = UUID.randomUUID().toString()
                it[this.choreId] = choreId
                it[this.familyId] = familyId
                it[fileId] = proofFileId
                it[uploadedAt] = System.currentTimeMillis()
                it[outcome] = ProofOutcome.SUBMITTED.name
            }
            recordChoreAudit(
                logger, familyId, choreId, actorId, ChoreAuditAction.PROOF_SUBMITTED,
                previousStatus, ChoreStatus.PENDING_APPROVAL, detail = proofFileId
            )
        }
        updated
    }

    override suspend fun isProofOfChore(choreId: String, familyId: String, fileId: String): Boolean = dbQuery {
        val inHistory = ChoreProofsTable.selectAll().where {
            (ChoreProofsTable.familyId eq familyId) and (ChoreProofsTable.choreId eq choreId) and
                (ChoreProofsTable.fileId eq fileId)
        }.any()
        // Chores stored before proof history existed only have the current pointer.
        inHistory || ChoresTable.selectAll().where {
            (ChoresTable.id eq choreId) and (ChoresTable.familyId eq familyId) and (ChoresTable.proofFileId eq fileId)
        }.any()
    }

    private fun ResultRow.toChore(proofs: Map<String, List<ChoreProof>>): Chore {
        return Chore(
            id = this[ChoresTable.id],
            familyId = this[ChoresTable.familyId],
            name = this[ChoresTable.name],
            description = this[ChoresTable.description],
            points = this[ChoresTable.points],
            status = ChoreStatus.valueOf(this[ChoresTable.status]),
            assignedTo = this[ChoresTable.assignedTo],
            createdBy = this[ChoresTable.createdBy],
            createdAt = this[ChoresTable.createdAt],
            updatedAt = this[ChoresTable.updatedAt],
            recurrence = org.aals.family.chore.core.domain.model.Recurrence.valueOf(this[ChoresTable.recurrence]),
            activeDays = this[ChoresTable.activeDays].split(",").mapNotNull { it.toIntOrNull() },
            activeWindowStart = this[ChoresTable.activeWindowStart],
            activeWindowEnd = this[ChoresTable.activeWindowEnd],
            penalty = this[ChoresTable.penalty],
            requiresPhotoProof = this[ChoresTable.requiresPhotoProof],
            iconName = this[ChoresTable.iconName],
            parentChoreId = this[ChoresTable.parentChoreId],
            dueDate = this[ChoresTable.dueDate],
            proofFileId = this[ChoresTable.proofFileId],
            proofs = proofs[this[ChoresTable.id]].orEmpty()
        )
    }
}
