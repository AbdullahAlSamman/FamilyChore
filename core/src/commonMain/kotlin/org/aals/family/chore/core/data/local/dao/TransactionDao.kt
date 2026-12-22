package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.TransactionEntity

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE userId = :userId ORDER BY timestamp DESC")
    fun getTransactionsForUser(userId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE familyId = :familyId ORDER BY timestamp DESC")
    fun getTransactionsForFamily(familyId: String): Flow<List<TransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransactions(transactions: List<TransactionEntity>)

    /** Transactions not yet confirmed by the server, oldest first. */
    @Query("SELECT * FROM transactions WHERE familyId = :familyId AND syncState != 'SYNCED' ORDER BY timestamp")
    suspend fun getPendingTransactions(familyId: String): List<TransactionEntity>

    @Query("UPDATE transactions SET syncState = 'SYNCED' WHERE id = :id AND familyId = :familyId")
    suspend fun markSynced(id: String, familyId: String)

    /**
     * Local copies of decisions that the pull of [pulledBy] did not replace; returns how many were deleted.
     * A child's pull holds only their own entries, so it says nothing about anyone else's.
     */
    @Query(
        "DELETE FROM transactions WHERE familyId = :familyId AND syncState = 'SYNCED' AND awaitsChoreId = id " +
            "AND (userId = :pulledBy OR EXISTS (SELECT 1 FROM UserEntity WHERE id = :pulledBy AND role = 'PARENT'))"
    )
    suspend fun deleteUnrecordedDecisions(familyId: String, pulledBy: String): Int

    @Query("DELETE FROM transactions WHERE id = :id AND familyId = :familyId")
    suspend fun deleteTransaction(id: String, familyId: String)

    @Query("DELETE FROM transactions WHERE familyId = :familyId")
    suspend fun clearTransactions(familyId: String)
}
