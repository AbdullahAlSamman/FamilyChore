package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    @BeforeTest
    fun setUp() {
        healthDataSource = FakeServerHealthDataSource()
        tokenStorage = FakeTokenStorage()
        repository = ConnectivityRepositoryImpl(healthDataSource, tokenStorage, testScope)
    }

    @Test
    fun `isServerReachable updates on checkHealth`() = runTest {
        tokenStorage.saveServerUrl("http://localhost:8080")
        
        repository.isServerReachable.test {
            assertThat(awaitItem()).isEqualTo(true) // Initial value

            healthDataSource.result = Result.Error(DataError.Network.SERVER_ERROR)
            repository.checkHealth()
            assertThat(awaitItem()).isEqualTo(false)

            healthDataSource.result = Result.Success(Unit)
            repository.checkHealth()
            assertThat(awaitItem()).isEqualTo(true)
        }
    }

    @Test
    fun `polls every 30s while reachable and every 5s while unreachable`() = runTest {
        tokenStorage.saveServerUrl("http://localhost:8080")
        ConnectivityRepositoryImpl(healthDataSource, tokenStorage, backgroundScope)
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

        healthDataSource.result = Result.Success(Unit)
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
        val repo = ConnectivityRepositoryImpl(healthDataSource, tokenStorage, backgroundScope)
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
    fun `poll interval depends on reachability`() {
        assertThat(ConnectivityRepositoryImpl.pollInterval(isReachable = true)).isEqualTo(30.seconds)
        assertThat(ConnectivityRepositoryImpl.pollInterval(isReachable = false)).isEqualTo(5.seconds)
    }
}

class FakeServerHealthDataSource : ServerHealthDataSource {
    var result: Result<Unit, DataError.Network> = Result.Success(Unit)
    var calls = 0
    override suspend fun checkHealth(serverUrl: String?): Result<Unit, DataError.Network> {
        calls++
        return result
    }
}
