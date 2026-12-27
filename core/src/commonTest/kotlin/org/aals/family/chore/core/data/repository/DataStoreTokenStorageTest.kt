package org.aals.family.chore.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import okio.FileSystem
import org.aals.family.chore.core.data.local.DataStorePinAttemptStore
import org.aals.family.chore.core.data.local.PinAttempts
import org.aals.family.chore.core.domain.model.UserSession
import kotlinx.coroutines.flow.first
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreTokenStorageTest {

    private lateinit var tokenStorage: DataStoreTokenStorage
    private lateinit var attemptStore: DataStorePinAttemptStore
    private lateinit var testScope: CoroutineScope
    private lateinit var testPath: okio.Path

    @BeforeTest
    fun setUp() {
        testScope = CoroutineScope(UnconfinedTestDispatcher() + Job())
        // Unique file in the platform temp dir (never the working directory)
        testPath = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "familychore_test_${kotlin.random.Random.nextInt()}.preferences_pb"
        
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            produceFile = { testPath },
            scope = testScope
        )
        tokenStorage = DataStoreTokenStorage(dataStore)
        attemptStore = DataStorePinAttemptStore(dataStore)
    }

    @AfterTest
    fun tearDown() {
        testScope.cancel()
        FileSystem.SYSTEM.delete(testPath, mustExist = false)
    }

    @Test
    fun `save and get token`() = runTest {
        tokenStorage.saveToken("test_token")
        assertThat(tokenStorage.getToken()).isEqualTo("test_token")
    }

    @Test
    fun `save and get family id`() = runTest {
        tokenStorage.saveFamilyId("family_123")
        assertThat(tokenStorage.getFamilyId()).isEqualTo("family_123")
    }

    @Test
    fun `save and get server url`() = runTest {
        tokenStorage.saveServerUrl("http://10.0.2.2:8080")
        assertThat(tokenStorage.getServerUrl()).isEqualTo("http://10.0.2.2:8080")
    }

    @Test
    fun `the server id is learned once and only for the chosen server`() = runTest {
        tokenStorage.saveServerUrl("http://10.0.0.1:8080")
        tokenStorage.learnServerId("http://10.0.0.9:8080", "other")
        assertThat(tokenStorage.getServerId()).isNull()

        tokenStorage.learnServerId("http://10.0.0.1:8080", "server-1")
        tokenStorage.learnServerId("http://10.0.0.1:8080", "server-2")
        assertThat(tokenStorage.getServerId()).isEqualTo("server-1")
    }

    @Test
    fun `a moved server keeps its id and a newly chosen one has none`() = runTest {
        tokenStorage.saveServerUrl("http://10.0.0.1:8080")
        tokenStorage.learnServerId("http://10.0.0.1:8080", "server-1")

        assertThat(tokenStorage.moveServer("server-1", "http://10.0.0.2:8080")).isEqualTo(true)
        assertThat(tokenStorage.getServerUrl()).isEqualTo("http://10.0.0.2:8080")
        assertThat(tokenStorage.getServerId()).isEqualTo("server-1")

        tokenStorage.saveServerUrl("http://10.0.0.3:8080")
        assertThat(tokenStorage.getServerId()).isNull()
        assertThat(tokenStorage.moveServer("server-1", "http://10.0.0.2:8080")).isEqualTo(false)
        assertThat(tokenStorage.getServerUrl()).isEqualTo("http://10.0.0.3:8080")
    }

    @Test
    fun `save and get server name`() = runTest {
        tokenStorage.saveServerName("Main Server")
        assertThat(tokenStorage.getServerName()).isEqualTo("Main Server")

        tokenStorage.saveServerName(null)
        assertThat(tokenStorage.getServerName()).isNull()
    }

    @Test
    fun `clear storage`() = runTest {
        tokenStorage.saveToken("token")
        tokenStorage.saveFamilyId("id")
        tokenStorage.clear()
        
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getFamilyId()).isNull()
    }

    @Test
    fun `clearAuth signs out but keeps the device credential and family`() = runTest {
        tokenStorage.saveDeviceToken("device")
        tokenStorage.saveSession(UserSession("session", "u1"))
        assertThat(tokenStorage.getSession()).isEqualTo(UserSession("session", "u1"))
        tokenStorage.saveFamilyId("f1")

        tokenStorage.clearAuth()

        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(tokenStorage.getDeviceToken()).isEqualTo("device")
        assertThat(tokenStorage.getFamilyId()).isEqualTo("f1")
    }

    @Test
    fun `clearPairing removes tokens and family but keeps mode and server`() = runTest {
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveServerUrl("http://10.0.2.2:8080")
        tokenStorage.learnServerId("http://10.0.2.2:8080", "server-1")
        tokenStorage.saveDeviceToken("device")
        tokenStorage.saveSession(UserSession("session", "u1"))
        assertThat(tokenStorage.getSession()).isEqualTo(UserSession("session", "u1"))
        tokenStorage.saveFamilyId("f1")
        tokenStorage.saveLastSyncedAt(5L)

        tokenStorage.clearPairing()

        assertThat(tokenStorage.getDeviceToken()).isNull()
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(tokenStorage.getFamilyId()).isNull()
        assertThat(tokenStorage.getOfflineMode()).isEqualTo(false)
        assertThat(tokenStorage.getServerUrl()).isEqualTo("http://10.0.2.2:8080")
        assertThat(tokenStorage.getServerId()).isNull()
    }

    @Test
    fun `a view-only user replaces any session and a session ends view only`() = runTest {
        tokenStorage.saveSession(UserSession("t1", "u1"))
        assertThat(tokenStorage.isViewOnly.first()).isEqualTo(false)

        tokenStorage.saveViewOnlyUser("u2")
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isEqualTo("u2")
        assertThat(tokenStorage.isViewOnly.first()).isEqualTo(true)

        tokenStorage.setOfflineMode(true)
        assertThat(tokenStorage.isViewOnly.first()).isEqualTo(false)
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveSession(UserSession("t2", "u2"))
        assertThat(tokenStorage.isViewOnly.first()).isEqualTo(false)
    }

    @Test
    fun `PIN attempts are kept per user`() = runTest {
        attemptStore.save("u1", PinAttempts(5, lockedUntil = 900L))
        attemptStore.save("u2", PinAttempts(1))
        assertThat(attemptStore.get("u1")).isEqualTo(PinAttempts(5, 900L))

        attemptStore.save("u1", PinAttempts(1))
        assertThat(attemptStore.get("u1")).isEqualTo(PinAttempts(1))
        attemptStore.clear("u1")
        assertThat(attemptStore.get("u1")).isEqualTo(PinAttempts())
        assertThat(attemptStore.get("u2")).isEqualTo(PinAttempts(1))
    }
}
