package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.FamilyEntity

@Dao
interface FamilyDao {
    @Query("SELECT * FROM FamilyEntity")
    fun getFamilies(): Flow<List<FamilyEntity>>
    
    @Upsert
    suspend fun upsertFamily(family: FamilyEntity)

    @Query("SELECT * FROM FamilyEntity WHERE id = :id")
    suspend fun getFamilyById(id: String): FamilyEntity?
}
