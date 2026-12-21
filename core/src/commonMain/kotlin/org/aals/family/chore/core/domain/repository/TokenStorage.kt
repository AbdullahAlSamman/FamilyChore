package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.UserSession

/**
 * Paired mode holds two server tokens: the device credential (family-scoped, kept across sign-outs)
 * and the session token of the signed-in user ([token], cleared on sign-out).
 */
interface TokenStorage {
    /** Session token of the signed-in user. */
    val token: Flow<String?>
    val familyId: Flow<String?>
    val userId: Flow<String?>
    val isOfflineMode: Flow<Boolean?>
    val serverUrl: Flow<String?>
    val serverName: Flow<String?>
    val language: Flow<String?>
    /** Epoch millis of the last successful data sync with the server; null if never synced. */
    val lastSyncedAt: Flow<Long?>

    suspend fun setOfflineMode(enabled: Boolean?)
    suspend fun getOfflineMode(): Boolean?
    suspend fun saveToken(token: String)
    suspend fun getToken(): String?
    /** Stores token and user in one write, so no reader pairs one user with another's token. */
    suspend fun saveSession(session: UserSession)
    /** Token and user from one read; null when no one is signed in. */
    suspend fun getSession(): UserSession?
    suspend fun saveDeviceToken(token: String)
    suspend fun getDeviceToken(): String?
    suspend fun saveFamilyId(familyId: String)
    suspend fun getFamilyId(): String?
    suspend fun saveUserId(userId: String)
    suspend fun getUserId(): String?
    suspend fun saveServerUrl(url: String)
    suspend fun getServerUrl(): String?
    suspend fun saveServerName(name: String)
    suspend fun getServerName(): String?
    suspend fun saveLanguage(languageCode: String)
    suspend fun getLanguage(): String?
    suspend fun saveLastSyncedAt(epochMillis: Long)
    suspend fun clear()
    /** Signs the user out: removes the session token and user, keeps the device credential and family. */
    suspend fun clearAuth()
    /** Unpairs the device: removes both tokens, user, family and last sync time; keeps mode, server and language. */
    suspend fun clearPairing()
}
