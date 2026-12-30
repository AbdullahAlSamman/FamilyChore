package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

interface AuthRepository {
    /** Creates the family and its founding parent with [pin] (plain; hashed here) and signs the parent in. */
    suspend fun createFamily(familyName: String, parentNickname: String, pin: String): Result<User, DataError.Network>
    suspend fun getFamilies(): Result<List<Family>, DataError.Network>
    suspend fun generatePairingToken(familyId: String): Result<String, DataError.Network>
    /** Whether the code a parent shows still works. */
    suspend fun getInviteStatus(familyId: String, pairingToken: String): Result<InviteStatus, DataError.Network>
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
    /** Signs [userId] in with [pin]; view only, from saved data, while the server is down. */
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
    /** Signs in a user who needs no PIN (a child without one); view only while the server is down. */
    suspend fun selectUser(userId: String): Result<Unit, DataError.Network>
    /** Gets the server session of a user signed in from saved data, once the server is back. */
    suspend fun renewSession(): SessionRenewal
    /** Signs the current user out; the device stays in its family. */
    suspend fun signOut()
    /** Unpairs the device: removes both tokens, user, family and the saved sign-ins; it has to join again. */
    suspend fun leaveFamily()
    suspend fun getCurrentUser(): Result<User, DataError.Network>
}
