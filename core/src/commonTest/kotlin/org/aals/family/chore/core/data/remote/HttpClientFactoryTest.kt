package org.aals.family.chore.core.data.remote

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import co.touchlab.kermit.StaticConfig
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpClientFactoryTest {

    @Test
    fun `merges base URL and relative path correctly`() = runTest {
        val engine = MockEngine { request ->
            assertEquals("localhost", request.url.host)
            assertEquals(8080, request.url.port)
            respond("OK")
        }

        val baseUrlProvider = object : BaseUrlProvider {
            override suspend fun getBaseUrl(): String = "http://localhost:8080/api/"
        }

        val client = HttpClientFactory.create(engine, baseUrlProvider, FakeTokenStorage(), Logger.withTag("Test"))

        client.get("auth/login")
    }

    @Test
    fun `does not overwrite absolute URL`() = runTest {
        val engine = MockEngine { request ->
            assertEquals("https://other-server.com/test", request.url.toString())
            respond("OK")
        }

        val baseUrlProvider = object : BaseUrlProvider {
            override suspend fun getBaseUrl(): String = "http://localhost:8080/api/"
        }

        val client = HttpClientFactory.create(engine, baseUrlProvider, FakeTokenStorage(), Logger.withTag("Test"))

        client.get("https://other-server.com/test")
    }

    @Test
    fun `auth requests are never logged - not even in debug builds`() = runTest {
        val lines = mutableListOf<String>()
        val writer = object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) { lines += message }
        }
        val engine = MockEngine { request ->
            respond(if ("auth" in request.url.segments) "secret-session-token" else "chore-list")
        }
        val baseUrlProvider = object : BaseUrlProvider {
            override suspend fun getBaseUrl(): String = "http://localhost:8080/"
        }
        val client = HttpClientFactory.create(
            engine, baseUrlProvider, FakeTokenStorage(), Logger(StaticConfig(logWriterList = listOf(writer)), "Test"), isDebug = true
        )

        client.post("auth/pin/verify") { setBody(TextContent("secret-pin-hash", ContentType.Application.Json)) }.bodyAsText()
        client.get("family/f1/chores").bodyAsText()

        val log = lines.joinToString("\n")
        assertFalse("secret" in log)
        assertFalse("auth/pin" in log)
        assertTrue("family/f1/chores" in log) // other debug logging still works
    }

    @Test
    fun `sends the current stored token on every request - not a cached one`() = runTest {
        val seen = mutableListOf<String?>()
        val engine = MockEngine { request ->
            seen += request.headers[HttpHeaders.Authorization]
            respond("OK")
        }
        val baseUrlProvider = object : BaseUrlProvider {
            override suspend fun getBaseUrl(): String = "http://localhost:8080/"
        }
        val tokenStorage = FakeTokenStorage()
        val client = HttpClientFactory.create(engine, baseUrlProvider, tokenStorage, Logger.withTag("Test"))

        tokenStorage.saveToken("parent-token")
        client.get("a")
        tokenStorage.clearAuth()
        client.get("b")
        tokenStorage.saveToken("child-token")
        client.get("c")
        // Signed out on a paired device: the device credential is sent instead.
        tokenStorage.saveDeviceToken("device-token")
        tokenStorage.clearAuth()
        client.get("d")

        assertEquals(listOf("Bearer parent-token", null, "Bearer child-token", "Bearer device-token"), seen)
    }
}
