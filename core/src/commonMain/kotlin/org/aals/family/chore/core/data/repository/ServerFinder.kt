package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull
import org.aals.family.chore.core.data.remote.ServerHealthDataSource
import org.aals.family.chore.core.domain.discovery.ServerDiscovery
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.Result
import kotlin.time.Duration.Companion.seconds

/** Looks for the paired server at a new address. It is recognised by its id, asked for without a token. */
class ServerFinder(
    private val serverDiscovery: ServerDiscovery,
    private val healthDataSource: ServerHealthDataSource,
    private val tokenStorage: TokenStorage,
    private val logger: Logger
) {
    /** Searches in rounds with growing pauses until the server is found and its address saved. Cancel to stop. */
    suspend fun findServer() {
        var pause = FIRST_PAUSE
        while (true) {
            // First, so a short outage starts no search.
            delay(pause)
            pause = minOf(pause * 2, MAX_PAUSE)
            val serverId = pairedServerId() ?: continue
            val url = withTimeoutOrNull(ROUND) { searchOnce(serverId) } ?: continue
            if (tokenStorage.moveServer(serverId, url)) {
                logger.i { "Paired server $serverId found at $url" }
                return
            }
        }
    }

    /** Null in single-device mode, without a pairing, and until the id is learned. */
    private suspend fun pairedServerId(): String? =
        if (tokenStorage.getOfflineMode() == true || tokenStorage.getDeviceToken() == null) null else tokenStorage.getServerId()

    private suspend fun searchOnce(serverId: String): String? =
        serverDiscovery.startDiscovery()
            .catch { logger.w(it) { "Server search failed" } }
            .filter { it.id == null || it.id == serverId }
            .firstOrNull { answersWith(serverId, it.url) } // an announcement can be old or wrong
            ?.url

    private suspend fun answersWith(serverId: String, url: String): Boolean =
        (withTimeoutOrNull(ANSWER_TIMEOUT) { healthDataSource.checkHealth(url) } as? Result.Success)?.data == serverId

    private companion object {
        val FIRST_PAUSE = 5.seconds
        val MAX_PAUSE = 60.seconds
        val ROUND = 10.seconds
        val ANSWER_TIMEOUT = 3.seconds
    }
}
