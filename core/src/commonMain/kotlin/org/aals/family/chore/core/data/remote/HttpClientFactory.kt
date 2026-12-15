package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.providers.BearerTokens
import io.ktor.client.plugins.auth.providers.bearer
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

object HttpClientFactory {
    fun create(
        engine: HttpClientEngine,
        baseUrlProvider: BaseUrlProvider,
        tokenStorage: TokenStorage,
        kermitLogger: KermitLogger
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
            }
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        kermitLogger.d { message }
                    }
                }
                level = LogLevel.ALL
            }
            install(Auth) {
                bearer {
                    loadTokens {
                        tokenStorage.getToken()?.let { BearerTokens(it, "") }
                    }
                    // No refreshTokens: server issues non-expiring placeholder tokens (see core/README.md).
                }
            }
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
