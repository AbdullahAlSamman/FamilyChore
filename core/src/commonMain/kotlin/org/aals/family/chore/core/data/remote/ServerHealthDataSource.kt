package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import org.aals.family.chore.core.domain.discovery.SERVER_ID_HEADER
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.map

interface ServerHealthDataSource {
    /** Asks the stored server, or the one at [serverUrl], and returns its id; null from a server without one. Sends no token. */
    suspend fun checkHealth(serverUrl: String? = null): Result<String?, DataError.Network>
}

class KtorServerHealthDataSource(
    private val httpClient: HttpClient
) : ServerHealthDataSource {
    override suspend fun checkHealth(serverUrl: String?): Result<String?, DataError.Network> {
        return safeCall<HttpResponse> {
            httpClient.get {
                attributes.put(WithoutToken, Unit)
                if (serverUrl != null) {
                    url(serverUrl)
                } else {
                    url("")
                }
            }
        }.map { it.headers[SERVER_ID_HEADER] }
    }
}
