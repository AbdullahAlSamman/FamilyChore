package org.aals.family.chore.core.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.aals.family.chore.core.domain.model.UserSession
import org.aals.family.chore.core.domain.repository.TokenStorage

class FakeTokenStorage : TokenStorage {
    private val _token = MutableStateFlow<String?>(null)
    private var deviceToken: String? = null
    private val _familyId = MutableStateFlow<String?>(null)
    private val _userId = MutableStateFlow<String?>(null)
    private val _serverUrl = MutableStateFlow<String?>(null)
    private val _serverName = MutableStateFlow<String?>(null)
    private val _language = MutableStateFlow<String?>(null)
    private val _lastSyncedAt = MutableStateFlow<Long?>(null)
    private val _isOfflineMode = MutableStateFlow<Boolean?>(null)

    override val token: Flow<String?> = _token
    override val familyId: Flow<String?> = _familyId
    override val userId: Flow<String?> = _userId
    override val serverUrl: Flow<String?> = _serverUrl
    override val serverName: Flow<String?> = _serverName
    override val language: Flow<String?> = _language
    override val lastSyncedAt: Flow<Long?> = _lastSyncedAt
    override val isOfflineMode: Flow<Boolean?> = _isOfflineMode
    override val isViewOnly: Flow<Boolean> = combine(_userId, _token, _isOfflineMode) { user, token, offline ->
        user != null && token == null && offline != true
    }.distinctUntilChanged()

    override suspend fun setOfflineMode(enabled: Boolean?) {
        _isOfflineMode.value = enabled
    }

    override suspend fun getOfflineMode(): Boolean? = _isOfflineMode.value

    override suspend fun saveToken(token: String) {
        _token.value = token
    }

    override suspend fun getToken(): String? = _token.value
    override suspend fun saveSession(session: UserSession) {
        saveToken(session.token)
        saveUserId(session.userId)
    }
    override suspend fun getSession(): UserSession? {
        return UserSession(getToken() ?: return null, getUserId() ?: return null)
    }
    /** Runs before a view-only user is saved, e.g. to hold the write back. */
    var beforeViewOnlySave: suspend () -> Unit = {}

    override suspend fun saveViewOnlyUser(userId: String) {
        beforeViewOnlySave()
        _token.value = null
        saveUserId(userId)
    }
    override suspend fun saveDeviceToken(token: String) { deviceToken = token }
    override suspend fun getDeviceToken(): String? = deviceToken

    override suspend fun saveFamilyId(familyId: String) {
        _familyId.value = familyId
    }

    override suspend fun getFamilyId(): String? = _familyId.value

    override suspend fun saveUserId(userId: String) {
        _userId.value = userId
    }

    override suspend fun getUserId(): String? = _userId.value

    override suspend fun saveServerUrl(url: String) {
        _serverUrl.value = url
        storedServerId = null
    }

    var storedServerId: String? = null
    override suspend fun getServerId(): String? = storedServerId
    override suspend fun learnServerId(url: String, serverId: String) {
        if (getServerUrl() == url && storedServerId == null) storedServerId = serverId
    }
    override suspend fun moveServer(serverId: String, url: String): Boolean {
        if (storedServerId != serverId) return false
        _serverUrl.value = url
        return true
    }

    override suspend fun getServerUrl(): String? = _serverUrl.value

    override suspend fun saveServerName(name: String?) {
        _serverName.value = name
    }

    override suspend fun getServerName(): String? = _serverName.value

    override suspend fun saveLanguage(languageCode: String) {
        _language.value = languageCode
    }

    override suspend fun getLanguage(): String? = _language.value
    override suspend fun saveLastSyncedAt(epochMillis: Long) { _lastSyncedAt.value = epochMillis }

    override suspend fun clear() {
        _token.value = null
        deviceToken = null
        _familyId.value = null
        _userId.value = null
        _serverUrl.value = null
        storedServerId = null
        _serverName.value = null
        _language.value = null
    }

    override suspend fun clearAuth() {
        _token.value = null
        _userId.value = null
    }

    /** Signs [userId] in with a session token, like PIN verify. */
    fun signIn(userId: String) {
        _token.value = "session-$userId"
        _userId.value = userId
    }

    override suspend fun clearPairing() {
        clearAuth()
        deviceToken = null
        storedServerId = null
        _familyId.value = null
        _lastSyncedAt.value = null
    }
}
