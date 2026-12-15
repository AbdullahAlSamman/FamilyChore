package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.domain.model.AppLanguage
import kotlin.test.Test

class AppPreferencesRepositoryImplTest {

    private val tokenStorage = FakeTokenStorage()
    private val repository = AppPreferencesRepositoryImpl(tokenStorage)

    @Test
    fun `getLanguage falls back to English when nothing stored`() = runTest {
        assertThat(repository.getLanguage()).isEqualTo(AppLanguage.ENGLISH)
    }

    @Test
    fun `getLanguage falls back to English for unknown code`() = runTest {
        tokenStorage.saveLanguage("xx")
        assertThat(repository.getLanguage()).isEqualTo(AppLanguage.ENGLISH)
    }

    @Test
    fun `setLanguage persists iso code and maps back`() = runTest {
        repository.setLanguage(AppLanguage.ARABIC)
        assertThat(tokenStorage.getLanguage()).isEqualTo(AppLanguage.ARABIC.isoCode)
        assertThat(repository.getLanguage()).isEqualTo(AppLanguage.ARABIC)
    }

    @Test
    fun `language flow maps stored codes and falls back to English`() = runTest {
        repository.language.test {
            assertThat(awaitItem()).isEqualTo(AppLanguage.ENGLISH)
            tokenStorage.saveLanguage(AppLanguage.ARABIC.isoCode)
            assertThat(awaitItem()).isEqualTo(AppLanguage.ARABIC)
            tokenStorage.saveLanguage("zz")
            assertThat(awaitItem()).isEqualTo(AppLanguage.ENGLISH)
        }
    }

    @Test
    fun `offline mode and server selection delegate to storage`() = runTest {
        assertThat(repository.getOfflineMode()).isNull()
        repository.setOfflineMode(true)
        assertThat(repository.getOfflineMode()).isEqualTo(true)

        repository.saveServerUrl("http://192.168.1.2:8080")
        repository.saveServerName("Home")
        assertThat(repository.getServerUrl()).isEqualTo("http://192.168.1.2:8080")
        assertThat(repository.getServerName()).isEqualTo("Home")
    }
}
