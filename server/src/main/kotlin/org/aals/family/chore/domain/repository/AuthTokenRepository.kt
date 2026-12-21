package org.aals.family.chore.domain.repository

/** Bearer tokens the server issues. Only a hash is stored; the raw token is returned once, at issue time. */
interface AuthTokenRepository {
    /** Issues a device credential for [familyId]: lets a paired device list members and start a user session. */
    suspend fun issueDeviceToken(familyId: String): String

    /** Issues a session for [userId] in [familyId]; the caller's role is read from the user row on each request. */
    suspend fun issueSessionToken(familyId: String, userId: String): String

    /** The stored token for [token], or null when it is unknown or revoked. */
    suspend fun resolve(token: String): StoredToken?

    /** Deletes [token]; true when it existed. */
    suspend fun revoke(token: String): Boolean
}

sealed interface StoredToken {
    val familyId: String

    data class Device(override val familyId: String) : StoredToken

    data class Session(override val familyId: String, val userId: String) : StoredToken
}
