package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.HttpClientPlugin
import io.ktor.client.request.HttpRequestPipeline
import io.ktor.util.AttributeKey
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.domain.repository.TokenStorage
import co.touchlab.kermit.Logger as KermitLogger

import io.ktor.client.plugins.websocket.WebSockets
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

object HttpClientFactory {
    /**
     * WebSocket heartbeat, matching the server's `pingPeriod`. A ping without a pong fails the socket,
     * so a server that vanished without closing TCP is noticed. The OkHttp engine ignores the plugin
     * setting and needs it on its own config (Android and JVM `platformModule`).
     */
    val WEBSOCKET_PING_INTERVAL: Duration = 15.seconds

    /** First path segment of the server's sign-in and pairing routes. */
    internal const val AUTH_ROUTE = "auth"

    fun create(
        engine: HttpClientEngine,
        baseUrlProvider: BaseUrlProvider,
        tokenStorage: TokenStorage,
        kermitLogger: KermitLogger,
        isDebug: Boolean = false
    ): HttpClient {
        return HttpClient(engine) {
            install(ContentNegotiation) {
                json(
                    json = Json {
                        ignoreUnknownKeys = true
                    }
                )
            }
            install(WebSockets) {
                pingIntervalMillis = WEBSOCKET_PING_INTERVAL.inWholeMilliseconds
            }
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        kermitLogger.d { message }
                    }
                }
                // Auth requests and answers carry PIN hashes, pairing codes and tokens: never logged, in any build.
                filter { request -> AUTH_ROUTE !in request.url.pathSegments }
                // Bodies carry family data and photos: only log them in debug builds.
                level = if (isDebug) LogLevel.ALL else LogLevel.INFO
                sanitizeHeader { header -> header == HttpHeaders.Authorization }
            }
            install(sessionBearerAuth(tokenStorage))
            // Must be installed before defaultRequest so relative URLs are still unresolved here.
            install(BaseUrlPlugin) { provider = baseUrlProvider }
            defaultRequest {
                contentType(ContentType.Application.Json)
            }
        }
    }
}

/**
 * Prepends the stored base URL to relative requests. Intercepts the request pipeline's `Before`
 * phase (suspend, no thread blocking). Installed before `defaultRequest`, whose own `Before`
 * interceptor would otherwise resolve relative URLs against `http://localhost` first.
 */
private class BaseUrlPlugin(private val baseUrlProvider: BaseUrlProvider) {
    companion object : HttpClientPlugin<BaseUrlProviderConfig, BaseUrlPlugin> {
        override val key = AttributeKey<BaseUrlPlugin>("BaseUrlPlugin")

        override fun prepare(block: BaseUrlProviderConfig.() -> Unit): BaseUrlPlugin =
            BaseUrlPlugin(BaseUrlProviderConfig().apply(block).provider)

        override fun install(plugin: BaseUrlPlugin, scope: HttpClient) {
            scope.requestPipeline.intercept(HttpRequestPipeline.Before) {
                val url = context.url
                if (url.host.isEmpty()) {
                    plugin.baseUrlProvider.getBaseUrl()?.let { baseUrlString ->
                        val originalPath = url.pathSegments.filter { it.isNotEmpty() }
                        url.takeFrom(baseUrlString)
                        if (originalPath.isNotEmpty()) {
                            url.pathSegments = url.pathSegments.filter { it.isNotEmpty() } + originalPath
                        }
                    }
                }
            }
        }
    }
}

private class BaseUrlProviderConfig {
    lateinit var provider: BaseUrlProvider
}

/** Request attribute: send no token, as the address may belong to another server. */
internal val WithoutToken = AttributeKey<Unit>("WithoutToken")

/**
 * Adds `Authorization: Bearer <token>` from [TokenStorage] on every request: the user's session token,
 * else the device credential (member list, PIN sign-in). Replaces Ktor's `Auth` bearer provider, which
 * caches the first loaded token and kept sending the previous user's token after logout or re-pairing.
 * The server issues non-expiring tokens, so there is nothing to refresh.
 */
internal fun sessionBearerAuth(tokenStorage: TokenStorage) = createClientPlugin("SessionBearerAuth") {
    onRequest { request, _ ->
        if (WithoutToken !in request.attributes && request.headers[HttpHeaders.Authorization] == null) {
            (tokenStorage.getToken() ?: tokenStorage.getDeviceToken())
                ?.let { request.headers.append(HttpHeaders.Authorization, "Bearer $it") }
        }
    }
}
