package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.ChoreEntity

@Dao
interface ChoreDao {
    @Query("SELECT * FROM ChoreEntity WHERE familyId = :familyId")
    fun getChores(familyId: String): Flow<List<ChoreEntity>>

    @Query("SELECT * FROM ChoreEntity WHERE assignedTo = :userId")
    fun getChoresForUser(userId: String): Flow<List<ChoreEntity>>

    @Query("SELECT * FROM ChoreEntity WHERE id = :choreId AND familyId = :familyId")
    suspend fun getChoreById(choreId: String, familyId: String): ChoreEntity?
    
    @Upsert
    suspend fun upsertChore(chore: ChoreEntity)

    /** Rows not yet confirmed by the server, oldest first. */
    @Query("SELECT * FROM ChoreEntity WHERE familyId = :familyId AND syncState != 'SYNCED' ORDER BY createdAt")
    suspend fun getPendingChores(familyId: String): List<ChoreEntity>

    @Query("DELETE FROM ChoreEntity WHERE id = :choreId AND familyId = :familyId")
    suspend fun deleteChore(choreId: String, familyId: String)

    @Query("UPDATE ChoreEntity SET iconName = :iconName WHERE id = :choreId AND familyId = :familyId")
    suspend fun updateChoreIcon(choreId: String, familyId: String, iconName: String)

    /** Shows a picture or preset picked on this device; [unsentPicture] is the same value if the server still lacks it. */
    @Query("UPDATE ChoreEntity SET iconName = :iconName, unsentPicture = :unsentPicture WHERE id = :choreId AND familyId = :familyId")
    suspend fun updateOwnPicture(choreId: String, familyId: String, iconName: String, unsentPicture: String?)

    /** Chores on the server whose picture it does not have yet, oldest change first. */
    @Query(
        "SELECT * FROM ChoreEntity WHERE familyId = :familyId AND unsentPicture = iconName " +
            "AND syncState != 'PENDING_CREATE' ORDER BY updatedAt"
    )
    suspend fun getChoresWithUnsentPicture(familyId: String): List<ChoreEntity>

    @Query("UPDATE ChoreEntity SET unsentPicture = NULL WHERE id = :choreId AND familyId = :familyId")
    suspend fun clearUnsentPicture(choreId: String, familyId: String)

    @Query("SELECT iconName FROM ChoreEntity WHERE id = :choreId AND familyId = :familyId")
    suspend fun getChoreIcon(choreId: String, familyId: String): String?

    @Query("SELECT COUNT(*) FROM ChoreEntity WHERE iconName = :iconName")
    suspend fun countChoresWithIcon(iconName: String): Int
}
