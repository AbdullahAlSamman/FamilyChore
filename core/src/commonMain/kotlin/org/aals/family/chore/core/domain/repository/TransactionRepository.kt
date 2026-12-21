package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

interface TransactionRepository {
    fun getTransactionsForUser(userId: String): Flow<List<Transaction>>
    fun getTransactionsForFamily(familyId: String): Flow<List<Transaction>>

    /** Sends queued transactions (T51), then pulls the family's transactions into Room. */
    suspend fun syncTransactions(familyId: String): Result<Unit, DataError>

    /** Saves and sends [transaction] like a chore create; with [awaits] it is sent only after the server confirms that status. */
    suspend fun addTransaction(
        transaction: Transaction,
        awaits: ChoreStatusConfirmation? = null
    ): Result<Unit, DataError>

    /** Queued transactions the server refused for good; see [RefusedChange]. Kept until collected, each delivered once. */
    val refusedChanges: Flow<RefusedChange>
}
