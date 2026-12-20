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

    /**
     * Saves [transaction] in Room and sends it to the server. When the server cannot be reached (or fails
     * with 5xx) it stays queued and is sent by the next [syncTransactions]; that is still a success. An error
     * means the server refused it for good: it was removed from this device and [refusedChanges] reports it.
     *
     * With [awaits], the transaction is only sent once the server has confirmed that chore status; it is
     * cancelled (removed, logged) if the server keeps another status or the chore is gone.
     */
    suspend fun addTransaction(
        transaction: Transaction,
        awaits: ChoreStatusConfirmation? = null
    ): Result<Unit, DataError>

    /** Queued transactions the server refused for good; see [RefusedChange]. Kept until collected, each delivered once. */
    val refusedChanges: Flow<RefusedChange>
}
