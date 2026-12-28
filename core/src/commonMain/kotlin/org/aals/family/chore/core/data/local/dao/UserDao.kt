package org.aals.family.chore.core.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.entity.UserEntity

@Dao
interface UserDao {
    @Query("SELECT * FROM UserEntity WHERE familyId = :familyId")
    fun getUsers(familyId: String): Flow<List<UserEntity>>
    
    @Upsert
    suspend fun upsertUser(user: UserEntity)

    @Query("SELECT * FROM UserEntity WHERE id = :userId")
    suspend fun getUserById(userId: String): UserEntity?

    @Query("SELECT profilePicture FROM UserEntity WHERE id = :userId")
    suspend fun getProfilePicture(userId: String): String?

    @Query("UPDATE UserEntity SET profilePicture = :profilePicture WHERE id = :userId")
    suspend fun updateProfilePicture(userId: String, profilePicture: String?)

    @Query("DELETE FROM UserEntity WHERE familyId = :familyId AND id NOT IN (:keepIds)")
    suspend fun deleteFamilyUsersExcept(familyId: String, keepIds: List<String>)

    @Query("UPDATE UserEntity SET pin = :pin WHERE id = :userId AND familyId = :familyId")
    suspend fun updatePin(userId: String, familyId: String, pin: String?)

    /** Only what `SavedSignIns` wrote: in single-device mode the column holds the only copy of the PIN. */
    @Query("UPDATE UserEntity SET pin = NULL WHERE familyId = :familyId AND (pin = 'none' OR pin LIKE 'pbkdf2$%')")
    suspend fun clearPins(familyId: String)

    /** Saves the server's copy of a user, keeping the columns only this device has: `pin` and `profilePicture`. */
    @Transaction
    suspend fun saveServerUser(user: UserEntity) {
        val saved = getUserById(user.id)?.takeIf { it.familyId == user.familyId }
        upsertUser(user.copy(pin = saved?.pin, profilePicture = saved?.profilePicture))
    }

    /** Makes the saved members of [familyId] exactly the server's [users], see [saveServerUser]. */
    @Transaction
    suspend fun replaceFamilyUsers(familyId: String, users: List<UserEntity>) {
        deleteFamilyUsersExcept(familyId, users.map { it.id })
        users.forEach { saveServerUser(it) }
    }
}
