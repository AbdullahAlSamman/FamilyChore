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

    /** Makes the saved members of [familyId] exactly [users]: upserts them and deletes everyone else. */
    @Transaction
    suspend fun replaceFamilyUsers(familyId: String, users: List<UserEntity>) {
        deleteFamilyUsersExcept(familyId, users.map { it.id })
        users.forEach { upsertUser(it) }
    }
}
