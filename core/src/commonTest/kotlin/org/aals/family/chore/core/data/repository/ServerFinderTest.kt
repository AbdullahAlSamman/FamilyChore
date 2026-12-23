package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.domain.discovery.DiscoveredServer
import org.aals.family.chore.core.domain.discovery.ServerDiscovery
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ServerFinderTest {

    private val discovery = FakeServerDiscovery()
    private val health = FakeServerHealthDataSource().apply { result = Result.Error(DataError.Network.NO_INTERNET) }
    private val tokens = FakeTokenStorage()
    private val finder = ServerFinder(discovery, health, tokens, Logger.withTag("Test"))

    private suspend fun pair() {
        tokens.saveServerUrl(OLD)
        tokens.learnServerId(OLD, ID)
        tokens.saveDeviceToken("device")
    }

    /** Whether the search ended within ten minutes. */
    private fun TestScope.finds(): Boolean {
        val search = backgroundScope.launch { finder.findServer() }
        advanceTimeBy(10.minutes)
        runCurrent()
        return search.isCompleted
    }

    @Test
    fun `the paired server is found at its new address`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("home", NEW, ID))
        health.answers[NEW] = Result.Success(ID)

        assertThat(finds()).isTrue()

        assertThat(tokens.getServerUrl()).isEqualTo(NEW)
        assertThat(tokens.getServerId()).isEqualTo(ID)
    }

    @Test
    fun `an announcement without an id is asked for it`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("home", NEW))
        health.answers[NEW] = Result.Success(ID)

        assertThat(finds()).isTrue()
    }

    @Test
    fun `a server that does not answer with the id is never used`() = runTest {
        pair()
        discovery.servers = listOf(
            DiscoveredServer("claims the id", "http://192.168.1.10:8080", ID),
            DiscoveredServer("older server", "http://192.168.1.11:8080"),
            DiscoveredServer("gone", "http://192.168.1.12:8080", ID),
        )
        health.answers["http://192.168.1.10:8080"] = Result.Success("other")
        health.answers["http://192.168.1.11:8080"] = Result.Success(null)

        assertThat(finds()).isFalse()

        assertThat(tokens.getServerUrl()).isEqualTo(OLD)
    }

    @Test
    fun `a server announced with another id is not even asked`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("neighbour", NEW, "other"))

        assertThat(finds()).isFalse()

        assertThat(health.calls).isEqualTo(0)
    }

    @Test
    fun `a silent address does not hold up the next one`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("silent", "http://192.168.1.10:8080", ID), DiscoveredServer("home", NEW, ID))
        health.answers[NEW] = Result.Success(ID)
        health.onCheck = { if (it != NEW) awaitCancellation() }

        assertThat(finds()).isTrue()
        assertThat(tokens.getServerUrl()).isEqualTo(NEW)
    }

    @Test
    fun `no search in single-device mode - without a pairing or without a known id`() = runTest {
        pair()
        tokens.setOfflineMode(true)
        assertThat(finds()).isFalse()

        tokens.setOfflineMode(false)
        tokens.clearPairing()
        assertThat(finds()).isFalse()

        tokens.saveDeviceToken("device")
        assertThat(finds()).isFalse()

        assertThat(discovery.started).isEqualTo(0)
    }

    @Test
    fun `a server chosen by the user during the search stays`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("home", NEW, ID))
        health.answers[NEW] = Result.Success(ID)
        health.onCheck = { tokens.saveServerUrl(CHOSEN) }

        assertThat(finds()).isFalse()

        assertThat(tokens.getServerUrl()).isEqualTo(CHOSEN)
    }

    @Test
    fun `a failing search is tried again with pauses of at most a minute`() = runTest {
        pair()
        discovery.failure = IllegalStateException("no network")
        assertThat(finds()).isFalse()
        val rounds = discovery.started

        // 5, 10, 20, 40 and 60 second pauses
        assertThat(rounds).isEqualTo(12)
    }

    @Test
    fun `an unreachable server is found and reported as reachable`() = runTest {
        pair()
        discovery.servers = listOf(DiscoveredServer("home", NEW, ID))
        health.answers[NEW] = Result.Success(ID)
        val connectivity = ConnectivityRepositoryImpl(health, tokens, finder, backgroundScope, Logger.withTag("Test"))
        runCurrent()
        assertThat(connectivity.isServerReachable.first()).isFalse()

        advanceTimeBy(6.seconds)
        runCurrent()

        assertThat(connectivity.isServerReachable.first()).isTrue()
        assertThat(tokens.getServerUrl()).isEqualTo(NEW)
        assertThat(discovery.running).isEqualTo(0)
    }

    @Test
    fun `the search stops when the server is back at its old address`() = runTest {
        pair()
        ConnectivityRepositoryImpl(health, tokens, finder, backgroundScope, Logger.withTag("Test"))
        advanceTimeBy(7.seconds)
        assertThat(discovery.running).isEqualTo(1)

        health.answers[OLD] = Result.Success(ID)
        advanceTimeBy(5.seconds)
        runCurrent()
        assertThat(discovery.running).isEqualTo(0)

        val started = discovery.started
        advanceTimeBy(5.minutes)
        assertThat(discovery.started).isEqualTo(started)
        assertThat(tokens.getServerUrl()).isEqualTo(OLD)
    }

    private companion object {
        const val ID = "server-1"
        const val OLD = "http://192.168.1.2:8080"
        const val NEW = "http://192.168.1.7:8080"
        const val CHOSEN = "http://192.168.1.20:8080"
    }
}

/** Finds [servers] at once and then goes on searching, like the real ones. */
class FakeServerDiscovery : ServerDiscovery {
    var servers = emptyList<DiscoveredServer>()
    var failure: Exception? = null
    var started = 0
    var running = 0

    override fun startDiscovery(): Flow<DiscoveredServer> = flow {
        failure?.let { throw it }
        emitAll(servers.asFlow())
        awaitCancellation()
    }.onStart {
        started++
        running++
    }.onCompletion { running-- }
}
