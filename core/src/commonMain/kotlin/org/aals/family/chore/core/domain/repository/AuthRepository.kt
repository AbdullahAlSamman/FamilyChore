package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

interface AuthRepository {
    /** Creates the family and its founding parent with [pin] (plain; hashed here) and signs the parent in. */
    suspend fun createFamily(familyName: String, parentNickname: String, pin: String): Result<User, DataError.Network>
    suspend fun getFamilies(): Result<List<Family>, DataError.Network>
    suspend fun generatePairingToken(familyId: String): Result<String, DataError.Network>
    suspend fun getPairingUsers(pairingToken: String): Result<List<User>, DataError.Network>
    suspend fun getFamilyMembers(familyId: String): Result<List<User>, DataError.Network>
    /** The members saved on this device, updated by every [getFamilyMembers]; empty if none. */
    fun observeFamilyMembers(familyId: String): Flow<List<User>>
    /** The members saved on this device; empty if none. */
    suspend fun getSavedFamilyMembers(familyId: String): List<User>
    /** Joins the family of [pairingToken] as [userId]: stores the device credential, no user session yet. */
    suspend fun confirmPairing(pairingToken: String, userId: String): Result<User, DataError.Network>
    /** Sets [userId]'s PIN; does not change who is signed in. */
    suspend fun setupPin(userId: String, pin: String): Result<Unit, DataError.Network>
    /** Signs [userId] in with [pin]. */
    suspend fun verifyPin(userId: String, pin: String): Result<Unit, DataError.Network>
    suspend fun addFamilyMember(
        familyId: String,
        nickname: String,
        role: UserRole,
        pin: String? = null,
        requiresPin: Boolean = true
    ): Result<User, DataError.Network>
    suspend fun updateUserPinRequirement(userId: String, requiresPin: Boolean): Result<Unit, DataError.Network>
    suspend fun getUser(userId: String): Result<User, DataError.Network>
    /** Signs in a user who needs no PIN (a child without one). */
    suspend fun selectUser(userId: String): Result<Unit, DataError.Network>
    /** Signs the current user out; the device stays in its family. */
    suspend fun signOut()
    suspend fun getCurrentUser(): Result<User, DataError.Network>
}
