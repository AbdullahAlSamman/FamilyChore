package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.RewardEntity
import org.aals.family.chore.core.data.local.entity.RewardRequestEntity
import org.aals.family.chore.core.data.local.entity.TransactionEntity
import org.aals.family.chore.core.domain.model.RewardRequestStatus

/** Rewards and requests. In single-device mode it also applies the points rules, each in one DB transaction. */
@Dao
interface RewardDao {
    @Query("SELECT * FROM rewards WHERE familyId = :familyId AND isRemoved = 0 ORDER BY createdAt, id")
    fun getRewards(familyId: String): Flow<List<RewardEntity>>

    @Query("SELECT * FROM rewards WHERE id = :id AND familyId = :familyId AND isRemoved = 0")
    suspend fun getReward(id: String, familyId: String): RewardEntity?

    @Upsert
    suspend fun upsertRewards(rewards: List<RewardEntity>)

    /** Returns how many rows changed: 0 if the family has no such reward. */
    @Query(
        "UPDATE rewards SET title = :title, description = :description, pointCost = :pointCost, iconName = :iconName " +
            "WHERE id = :id AND familyId = :familyId AND isRemoved = 0"
    )
    suspend fun updateReward(id: String, familyId: String, title: String, description: String, pointCost: Int, iconName: String?): Int

    @Query("UPDATE rewards SET isRemoved = 1 WHERE id = :id AND familyId = :familyId")
    suspend fun removeReward(id: String, familyId: String)

    @Query("DELETE FROM rewards WHERE familyId = :familyId")
    suspend fun deleteFamilyRewards(familyId: String)

    @Query("SELECT * FROM reward_requests WHERE familyId = :familyId ORDER BY createdAt DESC, id")
    fun getRequestsForFamily(familyId: String): Flow<List<RewardRequestEntity>>

    @Query("SELECT * FROM reward_requests WHERE familyId = :familyId AND userId = :userId ORDER BY createdAt DESC, id")
    fun getRequestsForUser(familyId: String, userId: String): Flow<List<RewardRequestEntity>>

    @Query("SELECT * FROM reward_requests WHERE id = :id AND familyId = :familyId")
    suspend fun getRequest(id: String, familyId: String): RewardRequestEntity?

    @Upsert
    suspend fun upsertRequests(requests: List<RewardRequestEntity>)

    @Query("SELECT COALESCE(SUM(amount), 0) FROM transactions WHERE userId = :userId AND familyId = :familyId")
    suspend fun getBalance(userId: String, familyId: String): Int

    @Query("SELECT COALESCE(SUM(pointCost), 0) FROM reward_requests WHERE userId = :userId AND familyId = :familyId AND status = 'OPEN'")
    suspend fun getReservedPoints(userId: String, familyId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: TransactionEntity)

    /**
     * Saves the server's answer: the family's rewards become exactly [rewards]. Requests are only added or updated:
     * the server never deletes one, and a child's pull lacks those of the other children on a shared device.
     */
    @Transaction
    suspend fun savePull(familyId: String, rewards: List<RewardEntity>, requests: List<RewardRequestEntity>) {
        deleteFamilyRewards(familyId)
        upsertRewards(rewards)
        upsertRequests(requests)
    }

    /** An approved request and its ledger entry, both or neither. */
    @Transaction
    suspend fun saveApproval(request: RewardRequestEntity, entry: TransactionEntity) {
        upsertRequests(listOf(request))
        insertEntry(entry)
    }

    /** Single-device mode: saves [request] if its reward still costs the same and the points not yet reserved are enough. */
    @Transaction
    suspend fun addRequest(request: RewardRequestEntity): LocalRequestResult {
        if (getRequest(request.id, request.familyId) != null) return LocalRequestResult.DONE
        if (getReward(request.rewardId, request.familyId)?.pointCost != request.pointCost) return LocalRequestResult.REWARD_CHANGED
        val available = getBalance(request.userId, request.familyId) - getReservedPoints(request.userId, request.familyId)
        if (available < request.pointCost) return LocalRequestResult.NOT_ENOUGH_POINTS
        upsertRequests(listOf(request))
        return LocalRequestResult.DONE
    }

    /** Single-device mode: closes an open request; [entry] takes the points of an approval. */
    @Transaction
    suspend fun closeRequest(closed: RewardRequestEntity, entry: TransactionEntity?): LocalRequestResult {
        val saved = getRequest(closed.id, closed.familyId)
        if (saved?.status == closed.status) return LocalRequestResult.DONE
        if (saved?.status != RewardRequestStatus.OPEN) return LocalRequestResult.ALREADY_DECIDED
        if (entry != null) {
            if (getBalance(saved.userId, saved.familyId) < saved.pointCost) return LocalRequestResult.NOT_ENOUGH_POINTS
            insertEntry(entry)
        }
        upsertRequests(listOf(closed))
        return LocalRequestResult.DONE
    }
}

/** Outcome of a request change in single-device mode. */
enum class LocalRequestResult { DONE, REWARD_CHANGED, NOT_ENOUGH_POINTS, ALREADY_DECIDED }
