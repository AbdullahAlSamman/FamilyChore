package org.aals.family.chore.core.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first

/** PINs tried in a row without success; [lockedUntil] is epoch millis. */
data class PinAttempts(val failures: Int = 0, val lockedUntil: Long? = null)

/** Keeps [PinAttempts] per user across restarts of the app. */
interface PinAttemptStore {
    suspend fun get(userId: String): PinAttempts
    suspend fun save(userId: String, attempts: PinAttempts)
    suspend fun clear(userId: String)
}

class DataStorePinAttemptStore(private val dataStore: DataStore<Preferences>) : PinAttemptStore {

    override suspend fun get(userId: String): PinAttempts {
        val preferences = dataStore.data.first()
        return PinAttempts(preferences[failuresKey(userId)] ?: 0, preferences[lockedUntilKey(userId)])
    }

    override suspend fun save(userId: String, attempts: PinAttempts) {
        dataStore.edit {
            it[failuresKey(userId)] = attempts.failures
            if (attempts.lockedUntil == null) it.remove(lockedUntilKey(userId)) else it[lockedUntilKey(userId)] = attempts.lockedUntil
        }
    }

    override suspend fun clear(userId: String) {
        dataStore.edit {
            it.remove(failuresKey(userId))
            it.remove(lockedUntilKey(userId))
        }
    }

    private fun failuresKey(userId: String) = intPreferencesKey("pin_failures_$userId")
    private fun lockedUntilKey(userId: String) = longPreferencesKey("pin_locked_until_$userId")
}
