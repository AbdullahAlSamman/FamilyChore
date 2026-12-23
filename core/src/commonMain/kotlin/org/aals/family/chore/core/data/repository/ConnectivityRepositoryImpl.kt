package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.aals.family.chore.core.data.remote.ServerHealthDataSource
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.onFailure
import org.aals.family.chore.core.domain.util.onSuccess
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Tracks whether the paired server answers its health check.
 *
 * Polls every [REACHABLE_POLL_INTERVAL] while the server is up and every [UNREACHABLE_POLL_INTERVAL]
 * while it is down, so a lost server is noticed and a returning one clears the warning quickly.
 * Any caller of [checkHealth] (for example the chore WebSocket after a drop) updates the state at once
 * and wakes the poller so it switches interval without waiting for the current sleep to end.
 * While the server is down, [ServerFinder] looks for it at a new address.
 */
class ConnectivityRepositoryImpl(
    private val healthDataSource: ServerHealthDataSource,
    private val tokenStorage: TokenStorage,
    private val serverFinder: ServerFinder,
    private val applicationScope: CoroutineScope,
    private val logger: Logger
) : ConnectivityRepository {

    private val _isServerReachable = MutableStateFlow(true)
    override val isServerReachable: Flow<Boolean> = _isServerReachable.asStateFlow()

    init {
        startPolling()
        searchWhileUnreachable()
    }

    override suspend fun checkHealth(): Result<Unit, DataError.Network> {
        val url = tokenStorage.getServerUrl()
        val result = healthDataSource.checkHealth(url).ofPairedServer(url)
        // The address changed meanwhile: this answer says nothing about the new one.
        if (tokenStorage.getServerUrl() != url) return checkHealth()
        return result
            .onSuccess { _isServerReachable.value = true }
            .onFailure { _isServerReachable.value = false }
    }

    /** An answer without the known id comes from something else that has the server's old address now. */
    private suspend fun Result<String?, DataError.Network>.ofPairedServer(url: String?): Result<Unit, DataError.Network> {
        val answeredId = when (this) {
            is Result.Error -> return this
            is Result.Success -> data
        }
        // Not paired yet: the family may still be created on whatever server is there by then.
        if (tokenStorage.getDeviceToken() == null) return Result.Success(Unit)
        val knownId = tokenStorage.getServerId()
        if (knownId != null && knownId != answeredId) {
            if (_isServerReachable.value) logger.w { "Not the paired server at $url: id $answeredId instead of $knownId" }
            return Result.Error(DataError.Network.SERVICE_UNAVAILABLE)
        }
        if (knownId == null && answeredId != null && url != null) tokenStorage.learnServerId(url, answeredId)
        return Result.Success(Unit)
    }

    private fun startPolling() {
        applicationScope.launch {
            while (true) {
                if (tokenStorage.getServerUrl() != null) {
                    checkHealth()
                }
                val reachable = _isServerReachable.value
                val interval = pollInterval(reachable)
                // Sleep for the interval, but wake early if someone else changes the state.
                withTimeoutOrNull(interval) { _isServerReachable.first { it != reachable } }
            }
        }
    }

    /** Runs beside the poller, so the server is also noticed when it returns to its old address. */
    private fun searchWhileUnreachable() {
        applicationScope.launch {
            _isServerReachable.collectLatest { reachable ->
                if (reachable) return@collectLatest
                do serverFinder.findServer() while (checkHealth() !is Result.Success)
            }
        }
    }

    companion object {
        val REACHABLE_POLL_INTERVAL: Duration = 30.seconds
        val UNREACHABLE_POLL_INTERVAL: Duration = 5.seconds

        fun pollInterval(isReachable: Boolean): Duration =
            if (isReachable) REACHABLE_POLL_INTERVAL else UNREACHABLE_POLL_INTERVAL
    }
}
