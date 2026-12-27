package org.aals.family.chore.core.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.aals.family.chore.core.domain.model.AppLanguage
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.TokenStorage

class AppPreferencesRepositoryImpl(
    private val tokenStorage: TokenStorage
) : AppPreferencesRepository {

    override val language: Flow<AppLanguage> = tokenStorage.language.map(::toLanguage)

    override suspend fun getLanguage(): AppLanguage = toLanguage(tokenStorage.getLanguage())

    override suspend fun setLanguage(language: AppLanguage) = tokenStorage.saveLanguage(language.isoCode)

    override suspend fun getOfflineMode(): Boolean? = tokenStorage.getOfflineMode()

    override suspend fun setOfflineMode(enabled: Boolean?) = tokenStorage.setOfflineMode(enabled)

    override suspend fun getServerUrl(): String? = tokenStorage.getServerUrl()

    override suspend fun saveServerUrl(url: String) = tokenStorage.saveServerUrl(url)

    override suspend fun getServerName(): String? = tokenStorage.getServerName()

    override suspend fun saveServerName(name: String?) = tokenStorage.saveServerName(name)

    private fun toLanguage(code: String?): AppLanguage =
        AppLanguage.entries.find { it.isoCode == code } ?: AppLanguage.ENGLISH
}
