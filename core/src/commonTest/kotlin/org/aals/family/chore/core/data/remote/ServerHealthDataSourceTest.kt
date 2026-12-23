package org.aals.family.chore.core.data.remote

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import co.touchlab.kermit.Logger
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import org.aals.family.chore.core.domain.discovery.SERVER_ID_HEADER
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test

class ServerHealthDataSourceTest {

    private val baseUrlProvider = object : BaseUrlProvider {
        override suspend fun getBaseUrl(): String = "http://localhost:8080"
    }

    @Test
    fun `checkHealth returns success when server responds 200`() = runTest {
        val engine = MockEngine {
            respond("OK", HttpStatusCode.OK)
        }
        val httpClient = HttpClientFactory.create(engine, baseUrlProvider, FakeTokenStorage(), Logger.withTag("Test"))
        val dataSource = KtorServerHealthDataSource(httpClient)

        val result = dataSource.checkHealth("http://localhost:8080")

        assertThat(result).isInstanceOf(Result.Success::class)
    }

    @Test
    fun `a health check returns the server id - and null from an older server`() = runTest {
        var headers = headersOf(SERVER_ID_HEADER, "server-1")
        val engine = MockEngine { respond("OK", HttpStatusCode.OK, headers) }
        val dataSource = KtorServerHealthDataSource(HttpClientFactory.create(engine, baseUrlProvider, FakeTokenStorage(), Logger.withTag("Test")))

        assertThat(dataSource.checkHealth()).isEqualTo(Result.Success("server-1"))
        headers = headersOf()
        assertThat(dataSource.checkHealth()).isEqualTo(Result.Success(null))
    }

    @Test
    fun `a health check sends no token - neither to the stored nor to another address`() = runTest {
        val seen = mutableListOf<Pair<String, String?>>()
        val engine = MockEngine { request ->
            seen += request.url.host to request.headers[HttpHeaders.Authorization]
            respond("OK")
        }
        val tokens = FakeTokenStorage().apply {
            saveDeviceToken("device")
            saveToken("session")
        }
        val dataSource = KtorServerHealthDataSource(HttpClientFactory.create(engine, baseUrlProvider, tokens, Logger.withTag("Test")))

        dataSource.checkHealth()
        dataSource.checkHealth("http://192.168.1.9:8080")

        assertThat(seen).isEqualTo(listOf("localhost" to null, "192.168.1.9" to null))
    }

    @Test
    fun `checkHealth returns error when server responds 500`() = runTest {
        val engine = MockEngine {
            respond("Error", HttpStatusCode.InternalServerError)
        }
        val httpClient = HttpClientFactory.create(engine, baseUrlProvider, FakeTokenStorage(), Logger.withTag("Test"))
        val dataSource = KtorServerHealthDataSource(httpClient)

        val result = dataSource.checkHealth("http://localhost:8080")

        assertThat(result).isInstanceOf(Result.Error::class)
    }
}
