package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.usecase.givesBack
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.aals.family.chore.domain.repository.TransactionRepository
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

class SqlTransactionRepository : TransactionRepository {

    override suspend fun getTransactionsForUser(userId: String, familyId: String): List<Transaction> = dbQuery {
        TransactionsTable.selectAll().where { (TransactionsTable.userId eq userId) and (TransactionsTable.familyId eq familyId) }
            .orderBy(TransactionsTable.timestamp to SortOrder.DESC)
            .map { it.toTransaction() }
    }

    override suspend fun getTransactionsForFamily(familyId: String): List<Transaction> = dbQuery {
        TransactionsTable.selectAll().where { TransactionsTable.familyId eq familyId }
            .orderBy(TransactionsTable.timestamp to SortOrder.DESC)
            .map { it.toTransaction() }
    }

    override suspend fun addTransaction(transaction: Transaction): AddTransactionResult = dbQuery {
        recordTransaction(transaction)
    }
}

internal fun ResultRow.toTransaction() = Transaction(
    id = this[TransactionsTable.id],
    familyId = this[TransactionsTable.familyId],
    userId = this[TransactionsTable.userId],
    adminId = this[TransactionsTable.adminId],
    amount = this[TransactionsTable.amount],
    type = TransactionType.valueOf(this[TransactionsTable.type]),
    timestamp = this[TransactionsTable.timestamp],
    note = this[TransactionsTable.note],
    behaviorId = this[TransactionsTable.behaviorId],
    comment = this[TransactionsTable.comment],
    revertsId = this[TransactionsTable.revertsId]
)

private fun hasDeductionFor(giveBack: Transaction): Boolean =
    TransactionsTable.selectAll().where { TransactionsTable.id eq giveBack.revertsId.orEmpty() }
        .singleOrNull()
        ?.toTransaction()
        ?.let { giveBack.givesBack(it) } == true

/** Call inside a DB transaction, so the row, the points and the caller's own change succeed or fail together. */
internal fun recordTransaction(transaction: Transaction): AddTransactionResult {
    val existingFamilyId = TransactionsTable.selectAll().where { TransactionsTable.id eq transaction.id }
        .singleOrNull()
        ?.get(TransactionsTable.familyId)
    return when {
        existingFamilyId == transaction.familyId -> {
            Logger.i { "Transaction ${transaction.id} already recorded for family ${transaction.familyId}; retry ignored" }
            AddTransactionResult.AlreadyRecorded
        }
        existingFamilyId != null -> {
            Logger.w { "Transaction id ${transaction.id} belongs to another family; refused for family ${transaction.familyId}" }
            AddTransactionResult.IdInUse
        }
        transaction.revertsId != null && !hasDeductionFor(transaction) -> {
            Logger.w { "Transaction ${transaction.id} gives back ${transaction.revertsId}, which is no matching deduction of family ${transaction.familyId}; refused" }
            AddTransactionResult.NoSuchDeduction
        }
        else -> {
            TransactionsTable.insert {
                it[id] = transaction.id
                it[familyId] = transaction.familyId
                it[userId] = transaction.userId
                it[adminId] = transaction.adminId
                it[amount] = transaction.amount
                it[type] = transaction.type.name
                it[timestamp] = transaction.timestamp
                it[note] = transaction.note
                it[behaviorId] = transaction.behaviorId
                it[comment] = transaction.comment
                it[revertsId] = transaction.revertsId
            }
            UsersTable.update({ (UsersTable.id eq transaction.userId) and (UsersTable.familyId eq transaction.familyId) }) {
                it[points] = points + transaction.amount
            }
            Logger.i {
                "Recorded transaction ${transaction.id} (family ${transaction.familyId}): ${transaction.amount} points, " +
                    "${transaction.type} for ${transaction.userId} by ${transaction.adminId ?: "unknown"}"
            }
            AddTransactionResult.Created
        }
    }
}
