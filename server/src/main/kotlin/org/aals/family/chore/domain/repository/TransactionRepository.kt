package org.aals.family.chore.domain.repository

import org.aals.family.chore.core.domain.model.Transaction

interface TransactionRepository {
    suspend fun getTransactionsForUser(userId: String, familyId: String): List<Transaction>
    suspend fun getTransactionsForFamily(familyId: String): List<Transaction>

    /**
     * Records [transaction] and adds its amount to the user's points, once per id. Clients retry a create
     * whose response was lost (T51 pending sync), so the same id must never change the points twice.
     */
    suspend fun addTransaction(transaction: Transaction): AddTransactionResult
}

sealed interface AddTransactionResult {
    /** New row stored and points updated. */
    data object Created : AddTransactionResult

    /** The same id is already recorded for this family (a retry): nothing changed. */
    data object AlreadyRecorded : AddTransactionResult

    /** The id belongs to another family's transaction: nothing changed. */
    data object IdInUse : AddTransactionResult
}
