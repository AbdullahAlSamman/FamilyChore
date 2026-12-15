package org.aals.family.chore.core.domain.repository

/** Authenticated session identity (token, family, user). Presentation talks to this, not to [TokenStorage]. */
interface SessionRepository {
    suspend fun getToken(): String?
    suspend fun saveToken(token: String)
    suspend fun getFamilyId(): String?
    suspend fun saveFamilyId(familyId: String)
    suspend fun saveUserId(userId: String)

    /** Clears token and user but keeps family and server selection. */
    suspend fun clearAuth()

    /** Clears everything, including family and server selection. */
    suspend fun clear()
}
