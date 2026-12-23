package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import co.touchlab.kermit.Logger
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.remote.ServerHealthDataSource
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectivityRepositoryImplTest {

    private lateinit var repository: ConnectivityRepositoryImpl
    private lateinit var healthDataSource: FakeServerHealthDataSource
    private lateinit var tokenStorage: FakeTokenStorage
    private val testScope = TestScope()
    private val serverFinder: ServerFinder
        get() = ServerFinder(FakeServerDiscovery(), healthDataSource, tokenStorage, Logger.withTag("Test"))

    @BeforeTest
    fun setUp() {
        healthDataSource = FakeServerHealthDataSource()
        tokenStorage = FakeTokenStorage()
        repository = ConnectivityRepositoryImpl(healthDataSource, tokenStorage, serverFinder, testScope, Logger.withTag("Test"))
    }

    @Test
    fun `isServerReachable updates on checkHealth`() = runTest {
        tokenStorage.saveServerUrl("http://localhost:8080")
        
        repository.isServerReachable.test {
            assertThat(awaitItem()).isEqualTo(true) // Initial value

            healthDataSource.result = Result.Error(DataError.Network.SERVER_ERROR)
            repository.checkHealth()
            assertThat(awaitItem()).isEqualTo(false)

            healthDataSource.result = Result.Success(null)
            repository.checkHealth()
            assertThat(awaitItem()).isEqualTo(true)
        }
    }

    @Test
    fun `polls every 30s while reachable and every 5s while unreachable`() = runTest {
        tokenStorage.saveServerUrl("http://localhost:8080")
        ConnectivityRepositoryImpl(healthDataSource, tokenStorage, serverFinder, backgroundScope, Logger.withTag("Test"))
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(1) // immediate check at start

        advanceTimeBy(29.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(1)

        healthDataSource.result = Result.Error(DataError.Network.NO_INTERNET)
        advanceTimeBy(1.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(2) // t=30s: now unreachable

        advanceTimeBy(5.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(3) // t=35s: fast poll

        healthDataSource.result = Result.Success(null)
        advanceTimeBy(5.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(4) // t=40s: back up

        advanceTimeBy(5.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(4) // slow poll again
    }

    @Test
    fun `an outside health failure wakes the poller into fast polling`() = runTest {
        tokenStorage.saveServerUrl("http://localhost:8080")
        val repo = ConnectivityRepositoryImpl(healthDataSource, tokenStorage, serverFinder, backgroundScope, Logger.withTag("Test"))
        runCurrent()

        advanceTimeBy(2.seconds)
        healthDataSource.result = Result.Error(DataError.Network.NO_INTERNET)
        repo.checkHealth() // e.g. the chore WebSocket noticed the drop
        runCurrent()
        val afterDrop = healthDataSource.calls

        advanceTimeBy(5.seconds)
        runCurrent()
        assertThat(healthDataSource.calls).isEqualTo(afterDrop + 1) // not waiting until t=30s
    }

    @Test
    fun `the server id is learned from the first answer after pairing`() = runTest {
        tokenStorage.saveServerUrl(OLD)
        tokenStorage.saveDeviceToken("device")
        healthDataSource.result = Result.Success("server-1")

        assertThat(repository.checkHealth()).isEqualTo(Result.Success(Unit))

        assertThat(tokenStorage.getServerId()).isEqualTo("server-1")
    }

    @Test
    fun `another server or anything else at the old address counts as unreachable`() = runTest {
        tokenStorage.saveServerUrl(OLD)
        tokenStorage.learnServerId(OLD, "server-1")
        tokenStorage.saveDeviceToken("device")

        for (answered in listOf("server-2", null)) {
            healthDataSource.result = Result.Success(answered)
            assertThat(repository.checkHealth()).isEqualTo(Result.Error(DataError.Network.SERVICE_UNAVAILABLE))
            assertThat(repository.isServerReachable.first()).isEqualTo(false)
        }
        assertThat(tokenStorage.getServerId()).isEqualTo("server-1")
    }

    @Test
    fun `a server seen before pairing does not count - only the one paired with`() = runTest {
        tokenStorage.saveServerUrl(OLD)
        healthDataSource.result = Result.Success("server-2")
        assertThat(repository.checkHealth()).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.getServerId()).isEqualTo(null)

        tokenStorage.saveDeviceToken("device")
        healthDataSource.result = Result.Success("server-1")
        assertThat(repository.checkHealth()).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.getServerId()).isEqualTo("server-1")
    }

    @Test
    fun `a late failure of the old address does not count for the new one`() = runTest {
        tokenStorage.saveServerUrl(OLD)
        healthDataSource.answers[OLD] = Result.Error(DataError.Network.REQUEST_TIMEOUT)
        healthDataSource.answers[NEW] = Result.Success("server-1")
        healthDataSource.onCheck = { if (it == OLD) tokenStorage.saveServerUrl(NEW) }

        assertThat(repository.checkHealth()).isEqualTo(Result.Success(Unit))
        assertThat(repository.isServerReachable.first()).isEqualTo(true)
    }

    @Test
    fun `poll interval depends on reachability`() {
        assertThat(ConnectivityRepositoryImpl.pollInterval(isReachable = true)).isEqualTo(30.seconds)
        assertThat(ConnectivityRepositoryImpl.pollInterval(isReachable = false)).isEqualTo(5.seconds)
    }
}

private const val OLD = "http://192.168.1.2:8080"
private const val NEW = "http://192.168.1.7:8080"

class FakeServerHealthDataSource : ServerHealthDataSource {
    var result: Result<String?, DataError.Network> = Result.Success(null)
    var calls = 0
    /** By address; [result] for any other. */
    val answers = mutableMapOf<String?, Result<String?, DataError.Network>>()
    var onCheck: suspend (String?) -> Unit = {}
    override suspend fun checkHealth(serverUrl: String?): Result<String?, DataError.Network> {
        calls++
        onCheck(serverUrl)
        return answers[serverUrl] ?: result
    }
}
