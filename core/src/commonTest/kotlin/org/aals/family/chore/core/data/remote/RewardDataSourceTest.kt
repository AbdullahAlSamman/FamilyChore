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
import org.aals.family.chore.core.data.remote.dto.AskForRewardRequest
import org.aals.family.chore.core.data.remote.dto.CloseRewardRequest
import org.aals.family.chore.core.data.remote.dto.CreateRewardRequest
import org.aals.family.chore.core.data.remote.dto.RewardDto
import org.aals.family.chore.core.data.remote.dto.RewardRequestDto
import org.aals.family.chore.core.data.remote.dto.RewardValuesDto
import org.aals.family.chore.core.data.remote.dto.RewardsResponse
import org.aals.family.chore.core.data.remote.dto.UpdateRewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test

class RewardDataSourceTest {

    private val calls = mutableListOf<String>()
    private val reward = RewardDto("r1", "f1", "Cinema", "", 30, createdAt = 1L)
    private val rewardJson = """{"id":"r1","familyId":"f1","title":"Cinema","description":"","pointCost":30,"createdAt":1}"""
    private val request = RewardRequestDto("q1", "f1", "r1", "u1", "Cinema", 30, status = RewardRequestStatus.OPEN, createdAt = 2L)
    private val requestJson =
        """{"id":"q1","familyId":"f1","rewardId":"r1","userId":"u1","rewardTitle":"Cinema","pointCost":30,"status":"OPEN","createdAt":2}"""

    private fun source(status: HttpStatusCode, answer: String = "") = RewardDataSource(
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
    fun `every call uses the family's reward routes`() = runTest {
        val values = RewardValuesDto("Cinema", "", 30)
        assertThat(source(HttpStatusCode.OK, """{"rewards":[$rewardJson],"requests":[$requestJson]}""").getRewards("f1"))
            .isEqualTo(Result.Success(RewardsResponse(listOf(reward), listOf(request))))
        assertThat(source(HttpStatusCode.Created, rewardJson).createReward("f1", CreateRewardRequest("r1", values))).isEqualTo(Result.Success(reward))
        assertThat(source(HttpStatusCode.OK, rewardJson).updateReward("f1", "r1", UpdateRewardRequest(values, seen = values.copy(pointCost = 20))))
            .isEqualTo(Result.Success(reward))
        assertThat(source(HttpStatusCode.NoContent).removeReward("f1", "r1")).isEqualTo(Result.Success(Unit))
        assertThat(source(HttpStatusCode.Created, requestJson).askForReward("f1", AskForRewardRequest("q1", "r1", 30))).isEqualTo(Result.Success(request))
        assertThat(source(HttpStatusCode.OK, requestJson).closeRequest("f1", "q1", CloseRewardRequest(RewardRequestStatus.CANCELLED)))
            .isEqualTo(Result.Success(request))

        assertThat(calls).containsExactly(
            "GET /family/f1/rewards",
            """POST /family/f1/rewards {"id":"r1","values":{"title":"Cinema","description":"","pointCost":30,"iconName":null}}""",
            """PATCH /family/f1/rewards/r1 {"values":{"title":"Cinema","description":"","pointCost":30,"iconName":null},"seen":{"title":"Cinema","description":"","pointCost":20,"iconName":null}}""",
            "DELETE /family/f1/rewards/r1",
            """POST /family/f1/reward-requests {"id":"q1","rewardId":"r1","seenPointCost":30}""",
            """PATCH /family/f1/reward-requests/q1 {"status":"CANCELLED"}"""
        )
    }

    @Test
    fun `an id with URL characters stays one part of the path`() = runTest {
        for (id in listOf("X?", "a/b", "a#b", "a%3Fb")) {
            source(HttpStatusCode.OK, requestJson).closeRequest("f1", id, CloseRewardRequest(RewardRequestStatus.APPROVED))
        }
        val values = RewardValuesDto("Cinema", "", 30)
        source(HttpStatusCode.OK, rewardJson).updateReward("f1", "X?", UpdateRewardRequest(values, seen = values))
        source(HttpStatusCode.NoContent).removeReward("f1", "X?")

        assertThat(calls.map { it.split(" ")[1] }).containsExactly(
            "/family/f1/reward-requests/X%3F",
            "/family/f1/reward-requests/a%2Fb",
            "/family/f1/reward-requests/a%23b",
            "/family/f1/reward-requests/a%253Fb",
            "/family/f1/rewards/X%3F",
            "/family/f1/rewards/X%3F"
        )
    }

    @Test
    fun `too few points are told apart from invalid data`() = runTest {
        val refused = source(HttpStatusCode.BadRequest, """{"message":"Not enough points","code":"NOT_ENOUGH_POINTS"}""")

        assertThat(refused.askForReward("f1", AskForRewardRequest("q1", "r1", 30))).isEqualTo(Result.Error(DataError.Network.NOT_ENOUGH_POINTS))
    }
}
