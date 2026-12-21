package org.aals.family.chore.core.domain.repository

/** Authenticated session identity (token, family, user). Presentation talks to this, not to [TokenStorage]. */
interface SessionRepository {
    /** Session token of the signed-in user. */
    suspend fun getToken(): String?
    suspend fun saveToken(token: String)
    /** Family-scoped device credential from pairing; survives sign-out. */
    suspend fun getDeviceToken(): String?
    suspend fun getFamilyId(): String?
    suspend fun saveFamilyId(familyId: String)
    suspend fun saveUserId(userId: String)

    /** Removes both tokens, user and family; the device has to join a family again. */
    suspend fun clearPairing()

    /** Clears everything, including family and server selection. */
    suspend fun clear()
}
