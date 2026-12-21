package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class SessionRepositoryImplTest {

    private val tokenStorage = FakeTokenStorage()
    private val repository = SessionRepositoryImpl(tokenStorage)

    @Test
    fun `saves and reads token and family id`() = runTest {
        repository.saveToken("t")
        repository.saveFamilyId("f1")
        repository.saveUserId("u1")

        assertThat(repository.getToken()).isEqualTo("t")
        assertThat(repository.getFamilyId()).isEqualTo("f1")
        assertThat(tokenStorage.getUserId()).isEqualTo("u1")
    }

    @Test
    fun `clear removes session data`() = runTest {
        repository.saveToken("t")
        repository.saveFamilyId("f1")

        repository.clear()

        assertThat(repository.getToken()).isNull()
        assertThat(repository.getFamilyId()).isNull()
    }

    @Test
    fun `clearPairing removes both tokens and the family`() = runTest {
        repository.saveToken("t")
        tokenStorage.saveDeviceToken("d")
        repository.saveFamilyId("f1")

        repository.clearPairing()

        assertThat(repository.getToken()).isNull()
        assertThat(repository.getDeviceToken()).isNull()
        assertThat(repository.getFamilyId()).isNull()
    }
}
