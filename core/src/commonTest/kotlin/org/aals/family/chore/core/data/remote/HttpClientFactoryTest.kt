package org.aals.family.chore.core.data.remote

import co.touchlab.kermit.Logger
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import kotlin.test.Test
import kotlin.test.assertEquals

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
