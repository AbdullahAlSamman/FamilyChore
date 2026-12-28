package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.usecase.availablePoints
import org.aals.family.chore.core.domain.usecase.redemptionTransaction
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.data.local.RewardRequestsTable
import org.aals.family.chore.data.local.RewardsTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.domain.repository.AddRewardResult
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.aals.family.chore.domain.repository.AskForRewardResult
import org.aals.family.chore.domain.repository.CloseRequestResult
import org.aals.family.chore.domain.repository.RewardAsk
import org.aals.family.chore.domain.repository.RewardRepository
import org.aals.family.chore.domain.repository.RewardValues
import org.aals.family.chore.domain.repository.UpdateRewardResult
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

class SqlRewardRepository : RewardRepository {

    /** One points check at a time, so two requests or approvals never count the same points. */
    private val pointsMutex = Mutex()

    override suspend fun getRewards(familyId: String): List<Reward> = dbQuery {
        RewardsTable.selectAll()
            .where { (RewardsTable.familyId eq familyId) and (RewardsTable.isRemoved eq false) }
            .orderBy(RewardsTable.createdAt to SortOrder.ASC, RewardsTable.id to SortOrder.ASC)
            .map { it.toReward() }
    }

    override suspend fun getRequests(familyId: String, userId: String?): List<RewardRequest> = dbQuery {
        val rows = if (userId == null) {
            RewardRequestsTable.selectAll().where { RewardRequestsTable.familyId eq familyId }
        } else {
            RewardRequestsTable.selectAll()
                .where { (RewardRequestsTable.familyId eq familyId) and (RewardRequestsTable.userId eq userId) }
        }
        rows.orderBy(RewardRequestsTable.createdAt to SortOrder.DESC, RewardRequestsTable.id to SortOrder.ASC)
            .map { it.toRewardRequest() }
    }

    override suspend fun addReward(reward: Reward, actorId: String): AddRewardResult = dbQuery {
        val row = RewardsTable.selectAll().where { RewardsTable.id eq reward.id }.singleOrNull()
        val existing = row?.toReward()
        when {
            existing == null -> {
                RewardsTable.insert {
                    it[id] = reward.id
                    it[familyId] = reward.familyId
                    it[title] = reward.title
                    it[description] = reward.description
                    it[pointCost] = reward.pointCost
                    it[iconName] = reward.iconName
                    it[createdAt] = reward.createdAt
                }
                recordRewardAudit(reward.familyId, reward.id, actorId, RewardAuditAction.CREATED, reward.values().describe())
                AddRewardResult.Created(reward)
            }
            existing.familyId == reward.familyId ->
                if (row[RewardsTable.isRemoved]) AddRewardResult.Removed else AddRewardResult.AlreadyAdded(existing)
            else -> {
                Logger.w { "Reward id ${reward.id} belongs to another family; refused for family ${reward.familyId}" }
                AddRewardResult.IdInUse
            }
        }
    }

    override suspend fun updateReward(
        familyId: String,
        rewardId: String,
        new: RewardValues,
        seen: RewardValues,
        actorId: String
    ): UpdateRewardResult = dbQuery {
        val old = findActive(familyId, rewardId) ?: return@dbQuery UpdateRewardResult.NotFound
        when {
            old.values() == new -> UpdateRewardResult.Updated(old)
            old.values() != seen -> {
                Logger.w { "Reward $rewardId (family $familyId) changed since $actorId opened it; edit refused" }
                UpdateRewardResult.ChangedMeanwhile
            }
            else -> {
                RewardsTable.update({ RewardsTable.id eq rewardId }) {
                    it[title] = new.title
                    it[description] = new.description
                    it[pointCost] = new.pointCost
                    it[iconName] = new.iconName
                }
                recordRewardAudit(familyId, rewardId, actorId, RewardAuditAction.CHANGED, "${old.values().describe()} -> ${new.describe()}")
                UpdateRewardResult.Updated(
                    old.copy(title = new.title, description = new.description, pointCost = new.pointCost, iconName = new.iconName)
                )
            }
        }
    }

    override suspend fun removeReward(familyId: String, rewardId: String, actorId: String): Boolean = dbQuery {
        val reward = findActive(familyId, rewardId) ?: return@dbQuery false
        RewardsTable.update({ RewardsTable.id eq rewardId }) { it[isRemoved] = true }
        recordRewardAudit(familyId, rewardId, actorId, RewardAuditAction.REMOVED, reward.values().describe())
        true
    }

    override suspend fun askForReward(ask: RewardAsk): AskForRewardResult = pointsMutex.withLock {
        dbQuery {
            val existing = RewardRequestsTable.selectAll().where { RewardRequestsTable.id eq ask.id }.singleOrNull()?.toRewardRequest()
            if (existing != null) {
                val isRetry = existing.familyId == ask.familyId && existing.userId == ask.userId && existing.rewardId == ask.rewardId
                if (isRetry) return@dbQuery AskForRewardResult.AlreadyAsked(existing)
            }
            if (existing != null || isLedgerId(ask.id)) {
                Logger.w { "Request id ${ask.id} of ${ask.userId} (family ${ask.familyId}) is already in use; refused" }
                return@dbQuery AskForRewardResult.IdInUse
            }
            val reward = findActive(ask.familyId, ask.rewardId) ?: return@dbQuery AskForRewardResult.NoSuchReward
            if (reward.pointCost != ask.seenPointCost) {
                Logger.w { "Reward ${reward.id} costs ${reward.pointCost}, not the ${ask.seenPointCost} that ${ask.userId} saw; request refused" }
                return@dbQuery AskForRewardResult.PriceChanged
            }
            val ownRequests = RewardRequestsTable.selectAll()
                .where { (RewardRequestsTable.familyId eq ask.familyId) and (RewardRequestsTable.userId eq ask.userId) }
                .map { it.toRewardRequest() }
            val available = availablePoints(ledgerOf(ask.userId, ask.familyId), ownRequests)
            if (available < reward.pointCost) {
                Logger.w { "Request of ${ask.userId} for reward ${reward.id} refused: $available of ${reward.pointCost} points available" }
                return@dbQuery AskForRewardResult.NotEnoughPoints
            }
            val request = RewardRequest(
                id = ask.id,
                familyId = ask.familyId,
                rewardId = reward.id,
                userId = ask.userId,
                rewardTitle = reward.title,
                pointCost = reward.pointCost,
                iconName = reward.iconName,
                createdAt = ask.now
            )
            RewardRequestsTable.insert {
                it[id] = request.id
                it[familyId] = request.familyId
                it[rewardId] = request.rewardId
                it[userId] = request.userId
                it[rewardTitle] = request.rewardTitle
                it[pointCost] = request.pointCost
                it[iconName] = request.iconName
                it[status] = request.status.name
                it[createdAt] = request.createdAt
            }
            recordRewardAudit(
                ask.familyId, reward.id, ask.userId, RewardAuditAction.REQUESTED, reward.values().describe(), requestId = request.id
            )
            AskForRewardResult.Created(request)
        }
    }

    override suspend fun closeRequest(
        familyId: String,
        requestId: String,
        status: RewardRequestStatus,
        actorId: String,
        now: Long,
        ownerId: String?
    ): CloseRequestResult = pointsMutex.withLock {
        dbQuery {
            val request = RewardRequestsTable.selectAll()
                .where { (RewardRequestsTable.id eq requestId) and (RewardRequestsTable.familyId eq familyId) }
                .singleOrNull()
                ?.toRewardRequest()
                ?.takeIf { ownerId == null || it.userId == ownerId }
                ?: return@dbQuery CloseRequestResult.NotFound
            if (request.status == status) return@dbQuery CloseRequestResult.AlreadyClosed(request)
            if (request.status != RewardRequestStatus.OPEN) {
                Logger.w { "Request $requestId (family $familyId) is already ${request.status}; $status by $actorId refused" }
                return@dbQuery CloseRequestResult.DecidedOtherwise
            }
            val action = when (status) {
                RewardRequestStatus.APPROVED -> RewardAuditAction.APPROVED
                RewardRequestStatus.DECLINED -> RewardAuditAction.DECLINED
                RewardRequestStatus.CANCELLED -> RewardAuditAction.CANCELLED
                RewardRequestStatus.OPEN -> error("A request is never opened again")
            }
            if (status == RewardRequestStatus.APPROVED) {
                val balance = ledgerOf(request.userId, familyId).sumOf { it.amount }
                if (balance < request.pointCost) {
                    Logger.w { "Approval of request $requestId (family $familyId) refused: $balance of ${request.pointCost} points left" }
                    return@dbQuery CloseRequestResult.NotEnoughPoints
                }
                // First, as nothing is written yet if the entry is refused.
                if (recordTransaction(redemptionTransaction(request, actorId, now)) != AddTransactionResult.Created) {
                    Logger.e { "Approval of request $requestId (family $familyId) refused: the ledger already has an entry with its id" }
                    return@dbQuery CloseRequestResult.EntryIdInUse
                }
            }
            RewardRequestsTable.update({ RewardRequestsTable.id eq requestId }) {
                it[RewardRequestsTable.status] = status.name
                it[decidedBy] = actorId
                it[decidedAt] = now
            }
            recordRewardAudit(
                familyId, request.rewardId, actorId, action,
                "${request.rewardTitle} (${request.pointCost}) of ${request.userId}", requestId = requestId
            )
            CloseRequestResult.Closed(request.copy(status = status, decidedBy = actorId, decidedAt = now))
        }
    }

    /** Used by an entry, or by a chore, whose points are booked under its own id once it is decided. */
    private fun isLedgerId(id: String): Boolean =
        TransactionsTable.selectAll().where { TransactionsTable.id eq id }.any() ||
            ChoresTable.selectAll().where { ChoresTable.id eq id }.any()

    private fun ledgerOf(userId: String, familyId: String): List<Transaction> = TransactionsTable.selectAll()
        .where { (TransactionsTable.userId eq userId) and (TransactionsTable.familyId eq familyId) }
        .map { it.toTransaction() }

    private fun findActive(familyId: String, rewardId: String): Reward? = RewardsTable.selectAll()
        .where { (RewardsTable.id eq rewardId) and (RewardsTable.familyId eq familyId) and (RewardsTable.isRemoved eq false) }
        .singleOrNull()
        ?.toReward()

    private fun Reward.values() = RewardValues(title, description, pointCost, iconName)

    private fun RewardValues.describe() = "$title ($pointCost)" + (iconName?.let { ", $it" } ?: "")

    private fun ResultRow.toReward() = Reward(
        id = this[RewardsTable.id],
        familyId = this[RewardsTable.familyId],
        title = this[RewardsTable.title],
        description = this[RewardsTable.description],
        pointCost = this[RewardsTable.pointCost],
        iconName = this[RewardsTable.iconName],
        createdAt = this[RewardsTable.createdAt]
    )

    private fun ResultRow.toRewardRequest() = RewardRequest(
        id = this[RewardRequestsTable.id],
        familyId = this[RewardRequestsTable.familyId],
        rewardId = this[RewardRequestsTable.rewardId],
        userId = this[RewardRequestsTable.userId],
        rewardTitle = this[RewardRequestsTable.rewardTitle],
        pointCost = this[RewardRequestsTable.pointCost],
        iconName = this[RewardRequestsTable.iconName],
        status = RewardRequestStatus.valueOf(this[RewardRequestsTable.status]),
        createdAt = this[RewardRequestsTable.createdAt],
        decidedBy = this[RewardRequestsTable.decidedBy],
        decidedAt = this[RewardRequestsTable.decidedAt]
    )
}
