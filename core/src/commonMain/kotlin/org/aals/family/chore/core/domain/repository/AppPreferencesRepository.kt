package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.AppLanguage

/** App-level preferences (language, usage mode, server selection). Presentation talks to this, not to [TokenStorage]. */
interface AppPreferencesRepository {
    val language: Flow<AppLanguage>
    suspend fun getLanguage(): AppLanguage
    suspend fun setLanguage(language: AppLanguage)

    suspend fun getOfflineMode(): Boolean?
    suspend fun setOfflineMode(enabled: Boolean?)

    suspend fun getServerUrl(): String?
    suspend fun saveServerUrl(url: String)
    suspend fun getServerName(): String?
    /** Null when the server has no known name, e.g. after connecting by its address. */
    suspend fun saveServerName(name: String?)
}
