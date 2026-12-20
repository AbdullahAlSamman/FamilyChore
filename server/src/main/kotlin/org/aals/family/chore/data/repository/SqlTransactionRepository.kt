package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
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
        // Check and insert in one DB transaction, so a retry never adds the points a second time.
        val existingFamilyId = TransactionsTable.selectAll().where { TransactionsTable.id eq transaction.id }
            .singleOrNull()
            ?.get(TransactionsTable.familyId)
        when {
            existingFamilyId == transaction.familyId -> {
                Logger.i { "Transaction ${transaction.id} already recorded for family ${transaction.familyId}; retry ignored" }
                AddTransactionResult.AlreadyRecorded
            }
            existingFamilyId != null -> {
                Logger.w { "Transaction id ${transaction.id} belongs to another family; refused for family ${transaction.familyId}" }
                AddTransactionResult.IdInUse
            }
            else -> {
                Logger.d { "Recording transaction in DB: ${transaction.id}" }
                TransactionsTable.insert {
                    it[id] = transaction.id
                    it[familyId] = transaction.familyId
                    it[userId] = transaction.userId
                    it[adminId] = transaction.adminId
                    it[amount] = transaction.amount
                    it[type] = transaction.type.name
                    it[timestamp] = transaction.timestamp
                    it[note] = transaction.note
                }

                // Update user's total points
                UsersTable.update({ UsersTable.id eq transaction.userId }) {
                    it[points] = points + transaction.amount
                }
                AddTransactionResult.Created
            }
        }
    }

    private fun ResultRow.toTransaction() = Transaction(
        id = this[TransactionsTable.id],
        familyId = this[TransactionsTable.familyId],
        userId = this[TransactionsTable.userId],
        adminId = this[TransactionsTable.adminId],
        amount = this[TransactionsTable.amount],
        type = TransactionType.valueOf(this[TransactionsTable.type]),
        timestamp = this[TransactionsTable.timestamp],
        note = this[TransactionsTable.note]
    )
}
