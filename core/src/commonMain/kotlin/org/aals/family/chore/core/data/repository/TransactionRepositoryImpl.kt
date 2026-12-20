package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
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
    // A channel, not a SharedFlow: a refusal found by a background sync waits for the next dashboard.
    private val _refusedChanges = Channel<RefusedChange>(REFUSED_BUFFER, BufferOverflow.DROP_OLDEST)
    override val refusedChanges: Flow<RefusedChange> = _refusedChanges.receiveAsFlow()

    override suspend fun syncTransactions(familyId: String): Result<Unit, DataError> {
        logger.d { "Syncing transactions for family: ${familyId}" }
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }
        return syncMutex.withLock {
            pushPendingTransactions(familyId)
            // The server's rows replace local ones as SYNCED; rows still queued are not on the server yet.
            transactionDataSource.getTransactions(familyId)
                .onSuccess { transactions ->
                    transactionDao.insertTransactions(transactions.map { it.toEntity() })
                }
                .map { Unit }
        }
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
            // Queued first, so a crash or lost response leaves it for the next sync to send.
            val queued = transaction.toEntity().copy(
                syncState = SyncState.PENDING_CREATE.name,
                awaitsChoreId = awaits?.choreId,
                awaitsChoreStatus = awaits?.status?.name
            )
            transactionDao.insertTransaction(queued)
            when (val outcome = push(queued)) {
                is PushOutcome.Refused -> Result.Error(outcome.error)
                PushOutcome.Cancelled -> Result.Error(DataError.Network.CONFLICT)
                else -> Result.Success(Unit)
            }
        }
    }

    /** Sends every queued transaction, oldest first. Caller holds [syncMutex]. */
    private suspend fun pushPendingTransactions(familyId: String) {
        val pending = transactionDao.getPendingTransactions(familyId)
        if (pending.isEmpty()) return
        logger.i { "Sending ${pending.size} queued transaction(s) for family $familyId" }
        // Stop at the first one that is not sent: the rest would wait for the same timeout, and order is kept.
        for (entity in pending) {
            if (push(entity) == PushOutcome.Queued) return // Waiting or Cancelled: go on with the next
        }
    }

    /**
     * Sends one queued transaction. The server records an id once (a retry is answered 200 without a
     * second points change), so sending again after a lost response is safe. A refused transaction is
     * deleted and reported. Caller holds [syncMutex].
     */
    private suspend fun push(entity: TransactionEntity): PushOutcome {
        awaitedChoreOutcome(entity)?.let { return it }
        return when (val result = transactionDataSource.addTransaction(entity.toDomain())) {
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

    /**
     * For a transaction held for a chore status: [PushOutcome.Waiting] while that change is still queued,
     * [PushOutcome.Cancelled] (row deleted) when the server has another status or the chore is gone, null
     * when it may be sent. The chore pull runs before this push, so a refused status is already replaced.
     */
    private suspend fun awaitedChoreOutcome(entity: TransactionEntity): PushOutcome? {
        val choreId = entity.awaitsChoreId ?: return null
        val chore = choreDao.getChoreById(choreId, entity.familyId)
        return when {
            chore != null && chore.syncState != SyncState.SYNCED.name -> PushOutcome.Waiting
            chore != null && chore.status == entity.awaitsChoreStatus -> null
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

    private companion object {
        /** Refused changes kept until a dashboard collects them; the oldest is dropped beyond this (each is logged). */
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
        note = note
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
        note = note
    )
}
