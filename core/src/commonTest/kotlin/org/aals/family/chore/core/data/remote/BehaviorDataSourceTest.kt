package org.aals.family.chore.core.data.remote

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.contentType
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.remote.dto.BehaviorDto
import org.aals.family.chore.core.data.remote.dto.CreateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.UpdateBehaviorRequest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test

class BehaviorDataSourceTest {

    private val calls = mutableListOf<String>()
    private val dto = BehaviorDto("b1", "f1", "Sharing", 5, 1L)
    private val dtoJson = """{"id":"b1","familyId":"f1","name":"Sharing","points":5,"createdAt":1}"""

    private fun source(status: HttpStatusCode, answer: String = "") = BehaviorDataSource(
        HttpClient(
            MockEngine { request ->
                val body = (request.body as? TextContent)?.text.orEmpty()
                calls += "${request.method.value} ${request.url.encodedPath} $body".trim()
                respond(answer, status, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        ) {
            install(ContentNegotiation) { json() }
            defaultRequest { contentType(ContentType.Application.Json) }
        }
    )

    @Test
    fun `every call uses the family's behavior route`() = runTest {
        assertThat(source(HttpStatusCode.OK, """{"behaviors":[$dtoJson]}""").getBehaviors("f1")).isEqualTo(Result.Success(listOf(dto)))
        assertThat(source(HttpStatusCode.Created, dtoJson).createBehavior("f1", CreateBehaviorRequest("b1", "Sharing", 5)))
            .isEqualTo(Result.Success(dto))
        assertThat(source(HttpStatusCode.OK, dtoJson).updateBehavior("f1", "b1", UpdateBehaviorRequest("Sharing", 5, seenName = "Share", seenPoints = 4)))
            .isEqualTo(Result.Success(dto))
        assertThat(source(HttpStatusCode.NoContent).removeBehavior("f1", "b1")).isEqualTo(Result.Success(Unit))

        assertThat(calls).containsExactly(
            "GET /family/f1/behaviors",
            """POST /family/f1/behaviors {"id":"b1","name":"Sharing","points":5}""",
            """PATCH /family/f1/behaviors/b1 {"name":"Sharing","points":5,"seenName":"Share","seenPoints":4}""",
            "DELETE /family/f1/behaviors/b1"
        )
    }

    @Test
    fun `a missing behavior is reported as not found`() = runTest {
        assertThat(source(HttpStatusCode.NotFound).removeBehavior("f1", "b1")).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
    }
}
