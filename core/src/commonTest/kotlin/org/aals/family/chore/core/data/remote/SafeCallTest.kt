package org.aals.family.chore.core.data.remote

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test

class SafeCallTest {

    @Test
    fun `responseToResult maps 401 to UNAUTHORIZED`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.Unauthorized)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))
    }

    @Test
    fun `responseToResult maps 404 to NOT_FOUND`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.NotFound)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
    }

    @Test
    fun `responseToResult maps 408 to REQUEST_TIMEOUT`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.RequestTimeout)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))
    }

    @Test
    fun `a 400 is a validation error unless its code says the time window is closed`() = runTest {
        suspend fun errorFor(body: String): Result<Unit, DataError.Network> {
            val client = HttpClient(MockEngine {
                respond(body, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/json"))
            }) { install(ContentNegotiation) { json() } }
            return responseToResult(client.get("/test"))
        }

        assertThat(errorFor("""{"message":"Late","code":"OUTSIDE_TIME_WINDOW"}"""))
            .isEqualTo(Result.Error(DataError.Network.OUTSIDE_TIME_WINDOW))
        assertThat(errorFor("""{"message":"Bad name"}""")).isEqualTo(Result.Error(DataError.Network.VALIDATION_ERROR))
        assertThat(errorFor("")).isEqualTo(Result.Error(DataError.Network.VALIDATION_ERROR))
    }

    @Test
    fun `a 400 is logged with its reason but never with the body or an auth answer`() = runTest {
        val lines = mutableListOf<String>()
        val previousWriters = Logger.config.logWriterList
        Logger.setLogWriters(object : LogWriter() {
            override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
                if ("refused with 400" in message) lines += message + throwable?.message.orEmpty()
            }
        })
        try {
            suspend fun refuse(path: String, body: String) {
                val client = HttpClient(MockEngine {
                    respond(body, HttpStatusCode.BadRequest, headersOf(HttpHeaders.ContentType, "application/json"))
                }) { install(ContentNegotiation) { json() } }
                client.get<Unit>(path)
            }
            refuse("/family/f1/chores", """{"message":"Late","code":"OUTSIDE_TIME_WINDOW"}""")
            refuse(
                "/family/f1/behaviors",
                """{"message":"Validation failed","validationErrors":[{"field":"name","errorCode":"EMPTY","message":"Invalid name"}]}"""
            )
            refuse("/family/f1/chores", """{"secret":"body"}""")
            refuse("/auth/pin/verify", """{"message":"secret"}""")
        } finally {
            Logger.setLogWriters(previousWriters)
        }

        assertThat(lines).containsExactly(
            "GET /family/f1/chores refused with 400: Late (code=OUTSIDE_TIME_WINDOW, fields=[])",
            "GET /family/f1/behaviors refused with 400: Validation failed (code=null, fields=[name=EMPTY])",
            "GET /family/f1/chores refused with 400, body not readable: JsonConvertException",
            "GET /auth/pin/verify refused with 400",
        )
    }

    @Test
    fun `responseToResult maps 409 to CONFLICT`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.Conflict)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.CONFLICT))
    }

    @Test
    fun `responseToResult maps 413 to PAYLOAD_TOO_LARGE`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.PayloadTooLarge)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.PAYLOAD_TOO_LARGE))
    }

    @Test
    fun `responseToResult maps 429 to TOO_MANY_REQUESTS`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.TooManyRequests)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.TOO_MANY_REQUESTS))
    }

    @Test
    fun `responseToResult maps 500 to SERVER_ERROR`() = runTest {
        val client = HttpClient(MockEngine {
            respond("", status = HttpStatusCode.InternalServerError)
        })
        val response = client.get("/test")
        val result = responseToResult<Unit>(response)
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.SERVER_ERROR))
    }

    @Test
    fun `responseToResult maps 2xx to Success`() = runTest {
        val client = HttpClient(MockEngine {
            respond("success", status = HttpStatusCode.OK)
        })
        val response = client.get("/test")
        val result = responseToResult<String>(response)
        
        assertThat(result).isEqualTo(Result.Success("success"))
    }

    @Test
    fun `safeCall returns NO_INTERNET on UnresolvedAddressException`() = runTest {
        val client = HttpClient(MockEngine {
            throw io.ktor.util.network.UnresolvedAddressException()
        })
        
        val result = client.get<Unit>("/test")
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
    }

    @Test
    fun `safeCall returns SERIALIZATION on SerializationException`() = runTest {
        val client = HttpClient(MockEngine {
            throw kotlinx.serialization.SerializationException()
        })
        
        val result = client.get<Unit>("/test")
        
        assertThat(result).isEqualTo(Result.Error(DataError.Network.SERIALIZATION))
    }
}
