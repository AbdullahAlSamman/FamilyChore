package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.dao.TransactionDao
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.local.entity.TransactionEntity
import org.aals.family.chore.core.data.remote.TransactionDataSource
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.UserSession
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.map
import org.aals.family.chore.core.domain.util.onSuccess
import kotlinx.coroutines.flow.map as flowMap

class TransactionRepositoryImpl(
    private val transactionDao: TransactionDao,
    private val choreDao: ChoreDao,
    private val transactionDataSource: TransactionDataSource,
    private val tokenStorage: TokenStorage,
    private val logger: Logger
) : TransactionRepository {

    override fun getTransactionsForUser(userId: String): Flow<List<Transaction>> {
        return transactionDao.getTransactionsForUser(userId).flowMap { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getTransactionsForFamily(familyId: String): Flow<List<Transaction>> {
        return transactionDao.getTransactionsForFamily(familyId).flowMap { entities ->
            entities.map { it.toDomain() }
        }
    }

    private val syncMutex = Mutex()
    // A channel, not a SharedFlow, so a background-sync refusal waits for a collector.
    private val _refusedChanges = Channel<RefusedChange>(REFUSED_BUFFER, BufferOverflow.DROP_OLDEST)
    override val refusedChanges: Flow<RefusedChange> = _refusedChanges.receiveAsFlow()

    override suspend fun syncTransactions(familyId: String): Result<Unit, DataError> {
        logger.d { "Syncing transactions for family: ${familyId}" }
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }
        return try {
            pushAndPull(familyId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Returned, not thrown: a failed write must not end the live updates that call this.
            logger.e(e) { "Transaction sync of family $familyId failed" }
            Result.Error(DataError.Local.UNKNOWN)
        }
    }

    private suspend fun pushAndPull(familyId: String): Result<Unit, DataError> =
        syncMutex.withLock {
            val session = tokenStorage.getSession()
            if (session == null) {
                logger.i { "No one signed in; transactions of family $familyId sync after the next sign-in" }
                return@withLock Result.Success(Unit)
            }
            pushPendingTransactions(familyId, session)
            // Server rows replace local ones as SYNCED; queued rows are not on the server yet.
            transactionDataSource.getTransactions(familyId)
                .onSuccess { transactions ->
                    transactionDao.insertTransactions(transactions.map { it.toEntity() })
                    val unrecorded = transactionDao.deleteUnrecordedDecisions(familyId, pulledBy = session.userId)
                    if (unrecorded > 0) logger.w { "Removed $unrecorded points entries of family $familyId the server did not record" }
                    settleOldDecisions(familyId, session, recordedIds = transactions.map { it.id }.toSet())
                }
                .map { Unit }
        }

    override suspend fun addTransaction(
        transaction: Transaction,
        awaits: ChoreStatusConfirmation?
    ): Result<Unit, DataError> {
        logger.d { "Adding transaction: ${transaction.id}" }
        if (tokenStorage.getOfflineMode() == true) {
            transactionDao.insertTransaction(transaction.toEntity())
            return Result.Success(Unit)
        }
        return syncMutex.withLock {
            // Queued first, so a crash or lost response leaves it for the next sync.
            val queued = transaction.toEntity().copy(
                syncState = SyncState.PENDING_CREATE.name,
                awaitsChoreId = awaits?.choreId,
                awaitsChoreStatus = awaits?.status?.name
            )
            transactionDao.insertTransaction(queued)
            // Judged by the next sync: a late socket message can show an older chore status right now.
            if (awaits != null) return@withLock Result.Success(Unit)
            // Signed out meanwhile: waits for its user.
            val session = tokenStorage.sessionFor(queued.adminId) ?: return@withLock Result.Success(Unit)
            when (val outcome = push(queued, session)) {
                is PushOutcome.Refused -> Result.Error(outcome.error)
                else -> Result.Success(Unit)
            }
        }
    }

    /** Sends the signed-in user's queued transactions, oldest first; others wait (see [sessionFor]). Caller holds [syncMutex]. */
    private suspend fun pushPendingTransactions(familyId: String, session: UserSession) {
        val pending = transactionDao.getPendingTransactions(familyId)
        if (pending.isEmpty()) return
        logger.i { "Sending queued transactions of user ${session.userId} for family $familyId (${pending.size} queued)" }
        // Stop at the first unsent one: keeps order, avoids repeated timeouts.
        // A decision's local copy is never sent, so it is settled whoever is signed in.
        for (entity in pending.filter { it.adminId == session.userId || it.awaitsChoreId == it.id }) {
            if (push(entity, session) == PushOutcome.Queued) return // Waiting or Cancelled: go on with the next
        }
    }

    /** Sends one queued transaction (resend-safe, server is idempotent by id); a refused one is deleted and reported. */
    private suspend fun push(entity: TransactionEntity, session: UserSession): PushOutcome {
        awaitedChoreOutcome(entity)?.let { return it }
        if (isDeductionQueued(entity)) return PushOutcome.Waiting
        return when (val result = transactionDataSource.addTransaction(entity.toDomain(), session.token)) {
            is Result.Success -> {
                transactionDao.markSynced(entity.id, entity.familyId)
                PushOutcome.Pushed
            }
            is Result.Error -> if (result.error.isServerRejection()) {
                logger.w { "Server refused queued transaction ${entity.id} (${entity.amount} points, ${result.error}); removing it from this device" }
                transactionDao.deleteTransaction(entity.id, entity.familyId)
                _refusedChanges.trySend(RefusedChange.PointsEntry(entity.familyId, entity.amount))
                PushOutcome.Refused(result.error)
            } else {
                logger.w { "Queued transaction ${entity.id} not sent yet: ${result.error}" }
                PushOutcome.Queued
            }
        }
    }

    /** Points given back before their deduction reached the server would be refused, so they wait for it. */
    private suspend fun isDeductionQueued(entity: TransactionEntity): Boolean {
        val deductionId = entity.revertsId ?: return false
        return transactionDao.getPendingTransactions(entity.familyId).any { it.id == deductionId }
    }

    /** Outcome of a decision's points, never sent as the server records its own; null for any other transaction. */
    private suspend fun awaitedChoreOutcome(entity: TransactionEntity): PushOutcome? {
        val choreId = entity.awaitsChoreId ?: return null
        val chore = choreDao.getChoreById(choreId, entity.familyId)
        return when {
            chore != null && chore.syncState != SyncState.SYNCED.name -> PushOutcome.Waiting
            chore != null && chore.status == entity.awaitsChoreStatus -> {
                if (entity.id == choreId) {
                    // The next pull replaces it by id, or removes it if the server recorded none.
                    transactionDao.markSynced(entity.id, entity.familyId)
                    PushOutcome.Pushed
                } else {
                    PushOutcome.Waiting // see settleOldDecisions
                }
            }
            else -> {
                logger.w {
                    "Cancelling transaction ${entity.id} (${entity.amount} points): chore $choreId is " +
                        "${chore?.status ?: "gone"} on the server, not ${entity.awaitsChoreStatus}"
                }
                transactionDao.deleteTransaction(entity.id, entity.familyId)
                PushOutcome.Cancelled
            }
        }
    }

    /**
     * Confirmed decisions queued before T39 under a random id, after a pull: dropped if the server recorded the
     * chore's points, else sent under the chore's id, which the server records only once. Caller holds [syncMutex].
     */
    private suspend fun settleOldDecisions(familyId: String, session: UserSession, recordedIds: Set<String>) {
        for (entity in transactionDao.getPendingTransactions(familyId).filter { it.adminId == session.userId }) {
            val choreId = entity.awaitsChoreId ?: continue
            if (entity.id == choreId || awaitedChoreOutcome(entity) != PushOutcome.Waiting) continue
            if (choreDao.getChoreById(choreId, familyId)?.syncState != SyncState.SYNCED.name) continue
            if (choreId !in recordedIds) {
                val entry = entity.toDomain().copy(id = choreId)
                val result = transactionDataSource.addTransaction(entry, session.token)
                if (result is Result.Error && !result.error.isServerRejection()) {
                    logger.w { "Points entry ${entity.id} from before T39 not sent yet: ${result.error}" }
                    return
                }
                if (result is Result.Error) {
                    logger.w { "Server refused points entry ${entity.id} from before T39 (${result.error}); removing it from this device" }
                    _refusedChanges.trySend(RefusedChange.PointsEntry(familyId, entity.amount))
                } else {
                    transactionDao.insertTransaction(entry.toEntity())
                }
            }
            logger.i { "Points entry ${entity.id} from before T39 settled as $choreId" }
            transactionDao.deleteTransaction(entity.id, familyId)
        }
    }

    private companion object {
        /** Max uncollected refusals; beyond this the oldest is dropped and logged. */
        const val REFUSED_BUFFER = 16
    }
}

fun TransactionEntity.toDomain(): Transaction {
    return Transaction(
        id = id,
        familyId = familyId,
        userId = userId,
        adminId = adminId,
        amount = amount,
        type = type,
        timestamp = timestamp,
        note = note,
        behaviorId = behaviorId,
        comment = comment,
        revertsId = revertsId
    )
}

fun Transaction.toEntity(): TransactionEntity {
    return TransactionEntity(
        id = id,
        familyId = familyId,
        userId = userId,
        adminId = adminId,
        amount = amount,
        type = type,
        timestamp = timestamp,
        note = note,
        behaviorId = behaviorId,
        comment = comment,
        revertsId = revertsId
    )
}
