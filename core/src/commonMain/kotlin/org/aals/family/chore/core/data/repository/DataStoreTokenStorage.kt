package org.aals.family.chore.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.aals.family.chore.core.domain.model.UserSession
import org.aals.family.chore.core.domain.repository.TokenStorage

class DataStoreTokenStorage(
    private val dataStore: DataStore<Preferences>
) : TokenStorage {

    private companion object {
        val KEY_TOKEN = stringPreferencesKey("token")
        val KEY_DEVICE_TOKEN = stringPreferencesKey("device_token")
        val KEY_OFFLINE_MODE = stringPreferencesKey("offline_mode")
        val KEY_FAMILY_ID = stringPreferencesKey("family_id")
        val KEY_USER_ID = stringPreferencesKey("user_id")
        val KEY_SERVER_URL = stringPreferencesKey("server_url")
        val KEY_SERVER_ID = stringPreferencesKey("server_id")
        val KEY_SERVER_NAME = stringPreferencesKey("server_name")
        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_LAST_SYNCED_AT = longPreferencesKey("last_synced_at")
    }

    override val token: Flow<String?> = dataStore.data.map { it[KEY_TOKEN] }
    override val isOfflineMode: Flow<Boolean?> = dataStore.data.map { it[KEY_OFFLINE_MODE]?.toBooleanStrictOrNull() }
    override val familyId: Flow<String?> = dataStore.data.map { it[KEY_FAMILY_ID] }
    override val userId: Flow<String?> = dataStore.data.map { it[KEY_USER_ID] }
    override val serverUrl: Flow<String?> = dataStore.data.map { it[KEY_SERVER_URL] }
    override val serverName: Flow<String?> = dataStore.data.map { it[KEY_SERVER_NAME] }
    override val language: Flow<String?> = dataStore.data.map { it[KEY_LANGUAGE] }
    override val lastSyncedAt: Flow<Long?> = dataStore.data.map { it[KEY_LAST_SYNCED_AT] }
    override val isViewOnly: Flow<Boolean> = dataStore.data
        .map { it[KEY_USER_ID] != null && it[KEY_TOKEN] == null && it[KEY_OFFLINE_MODE]?.toBooleanStrictOrNull() != true }
        .distinctUntilChanged()

    override suspend fun setOfflineMode(enabled: Boolean?) {
        dataStore.edit { 
            if (enabled == null) it.remove(KEY_OFFLINE_MODE)
            else it[KEY_OFFLINE_MODE] = enabled.toString()
        }
    }

    override suspend fun getOfflineMode(): Boolean? {
        return dataStore.data.map { it[KEY_OFFLINE_MODE]?.toBooleanStrictOrNull() }.first()
    }

    override suspend fun saveToken(token: String) {
        dataStore.edit { it[KEY_TOKEN] = token }
    }

    override suspend fun getToken(): String? {
        return dataStore.data.map { it[KEY_TOKEN] }.first()
    }

    override suspend fun saveSession(session: UserSession) {
        dataStore.edit {
            it[KEY_TOKEN] = session.token
            it[KEY_USER_ID] = session.userId
        }
    }

    override suspend fun getSession(): UserSession? {
        val preferences = dataStore.data.first()
        return UserSession(
            token = preferences[KEY_TOKEN] ?: return null,
            userId = preferences[KEY_USER_ID] ?: return null
        )
    }

    override suspend fun saveViewOnlyUser(userId: String) {
        dataStore.edit {
            it.remove(KEY_TOKEN)
            it[KEY_USER_ID] = userId
        }
    }

    override suspend fun saveDeviceToken(token: String) {
        dataStore.edit { it[KEY_DEVICE_TOKEN] = token }
    }

    override suspend fun getDeviceToken(): String? {
        return dataStore.data.map { it[KEY_DEVICE_TOKEN] }.first()
    }

    override suspend fun saveFamilyId(familyId: String) {
        dataStore.edit { it[KEY_FAMILY_ID] = familyId }
    }

    override suspend fun getFamilyId(): String? {
        return dataStore.data.map { it[KEY_FAMILY_ID] }.first()
    }

    override suspend fun saveUserId(userId: String) {
        dataStore.edit { it[KEY_USER_ID] = userId }
    }

    override suspend fun getUserId(): String? {
        return dataStore.data.map { it[KEY_USER_ID] }.first()
    }

    override suspend fun saveServerUrl(url: String) {
        dataStore.edit {
            it[KEY_SERVER_URL] = url
            it.remove(KEY_SERVER_ID)
        }
    }

    override suspend fun getServerId(): String? = dataStore.data.first()[KEY_SERVER_ID]

    override suspend fun learnServerId(url: String, serverId: String) {
        dataStore.edit {
            if (it[KEY_SERVER_URL] == url && it[KEY_SERVER_ID] == null) it[KEY_SERVER_ID] = serverId
        }
    }

    override suspend fun moveServer(serverId: String, url: String): Boolean {
        val preferences = dataStore.edit {
            if (it[KEY_SERVER_ID] == serverId) it[KEY_SERVER_URL] = url
        }
        return preferences[KEY_SERVER_ID] == serverId
    }

    override suspend fun getServerUrl(): String? {
        return dataStore.data.map { it[KEY_SERVER_URL] }.first()
    }

    override suspend fun saveServerName(name: String?) {
        dataStore.edit { if (name == null) it.remove(KEY_SERVER_NAME) else it[KEY_SERVER_NAME] = name }
    }

    override suspend fun getServerName(): String? {
        return dataStore.data.map { it[KEY_SERVER_NAME] }.first()
    }

    override suspend fun saveLanguage(languageCode: String) {
        dataStore.edit { it[KEY_LANGUAGE] = languageCode }
    }

    override suspend fun getLanguage(): String? {
        return dataStore.data.map { it[KEY_LANGUAGE] }.first()
    }

    override suspend fun saveLastSyncedAt(epochMillis: Long) {
        dataStore.edit { it[KEY_LAST_SYNCED_AT] = epochMillis }
    }

    override suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    override suspend fun clearAuth() {
        dataStore.edit { preferences ->
            preferences.remove(KEY_TOKEN)
            preferences.remove(KEY_USER_ID)
        }
    }

    override suspend fun clearPairing() {
        dataStore.edit { preferences ->
            preferences.remove(KEY_TOKEN)
            preferences.remove(KEY_DEVICE_TOKEN)
            preferences.remove(KEY_USER_ID)
            preferences.remove(KEY_FAMILY_ID)
            preferences.remove(KEY_SERVER_ID)
            preferences.remove(KEY_LAST_SYNCED_AT)
        }
    }
}
