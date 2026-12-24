package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.BehaviorEntity

@Dao
interface BehaviorDao {
    @Query("SELECT * FROM behaviors WHERE familyId = :familyId AND isRemoved = 0 ORDER BY createdAt, id")
    fun getBehaviors(familyId: String): Flow<List<BehaviorEntity>>

    @Upsert
    suspend fun upsertBehaviors(behaviors: List<BehaviorEntity>)

    /** Returns how many rows changed: 0 if the family has no such behavior. */
    @Query("UPDATE behaviors SET name = :name, points = :points WHERE id = :id AND familyId = :familyId AND isRemoved = 0")
    suspend fun updateBehavior(id: String, familyId: String, name: String, points: Int): Int

    @Query("UPDATE behaviors SET isRemoved = 1 WHERE id = :id AND familyId = :familyId")
    suspend fun removeBehavior(id: String, familyId: String)

    @Query("DELETE FROM behaviors WHERE familyId = :familyId")
    suspend fun deleteFamilyBehaviors(familyId: String)

    /** Makes the saved list of [familyId] exactly [behaviors]. */
    @Transaction
    suspend fun replaceFamilyBehaviors(familyId: String, behaviors: List<BehaviorEntity>) {
        deleteFamilyBehaviors(familyId)
        upsertBehaviors(behaviors)
    }
}
