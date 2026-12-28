package org.aals.family.chore.reward

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.chore.sync.choreSyncRoutes
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.data.remote.dto.RewardsResponse
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.RewardAuditTable
import org.aals.family.chore.data.local.RewardRequestsTable
import org.aals.family.chore.data.local.RewardsTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.repository.SqlBehaviorRepository
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.data.repository.SqlRewardRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.transaction.transactionRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Who may manage, ask for and decide on rewards, and what that does to the points. */
class RewardRoutesTest {

    private val testDir = File("data_test_reward_routes")
    private val fixture = TestFamilies()
    private val rewards = SqlRewardRepository()
    private val ledger = SqlTransactionRepository()
    private val sessions = ChoreSessionManager()
    private var now = 100L

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction {
            SchemaUtils.create(
                *TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable, TransactionsTable,
                RewardsTable, RewardRequestsTable, RewardAuditTable
            )
        }
        fixture.insert()
        points("start", 50)
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun points(id: String, amount: Int, user: String = "u1") = runBlocking {
        val type = if (amount > 0) TransactionType.BONUS else TransactionType.PENALTY
        ledger.addTransaction(Transaction(id, "f1", user, "p1", amount, type, 1L, "Dishes"))
    }

    private fun app(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            install(io.ktor.server.websocket.WebSockets)
            configureAuthentication(fixture.tokens, fixture.families)
            routing {
                rewardRoutes(rewards, sessions) { now }
                transactionRoutes(ledger, fixture.families, SqlBehaviorRepository(), sessions) { now }
                choreSyncRoutes(sessions)
            }
        }
        block()
    }

    private fun values(title: String = "Cinema", cost: Int = 30, description: String = "", icon: String? = null) =
        """{"title":"$title","description":"$description","pointCost":$cost${icon?.let { ""","iconName":"$it"""" } ?: ""}}"""

    private suspend fun ApplicationTestBuilder.create(id: String = "r1", values: String = values(), user: String = "p1", family: String = "f1") =
        client.post("/family/$family/rewards") {
            bearerAuth(fixture.session(user)); contentType(ContentType.Application.Json); setBody("""{"id":"$id","values":$values}""")
        }

    private suspend fun ApplicationTestBuilder.change(values: String, seen: String, user: String = "p1", family: String = "f1") =
        client.patch("/family/$family/rewards/r1") {
            bearerAuth(fixture.session(user)); contentType(ContentType.Application.Json); setBody("""{"values":$values,"seen":$seen}""")
        }

    private suspend fun ApplicationTestBuilder.remove(user: String = "p1", family: String = "f1") =
        client.delete("/family/$family/rewards/r1") { bearerAuth(fixture.session(user)) }

    private suspend fun ApplicationTestBuilder.ask(
        id: String, user: String = "u1", reward: String = "r1", seenCost: Int = 30, family: String = "f1"
    ) = client.post("/family/$family/reward-requests") {
        bearerAuth(fixture.session(user)); contentType(ContentType.Application.Json)
        setBody("""{"id":"$id","rewardId":"$reward","seenPointCost":$seenCost}""")
    }

    private suspend fun ApplicationTestBuilder.close(id: String, status: String, user: String = "p1", family: String = "f1") =
        client.patch("/family/$family/reward-requests/$id") {
            bearerAuth(fixture.session(user)); contentType(ContentType.Application.Json); setBody("""{"status":"$status"}""")
        }

    private suspend fun ApplicationTestBuilder.list(user: String = "p1"): RewardsResponse =
        Json.decodeFromString(client.get("/family/f1/rewards") { bearerAuth(fixture.session(user)) }.bodyAsText())

    private suspend fun HttpResponse.error() = Json.decodeFromString<ErrorResponse>(bodyAsText())

    private fun redemptions() = runBlocking { ledger.getTransactionsForFamily("f1") }.filter { it.type == TransactionType.REDEMPTION }

    private fun balance(user: String = "u1") = runBlocking { ledger.getTransactionsForUser(user, "f1") }.sumOf { it.amount }

    private fun audit() = transaction { RewardAuditTable.selectAll().map { it[RewardAuditTable.action] to it[RewardAuditTable.actorId] } }

    @Test
    fun `a parent adds - changes and removes a reward that everyone in the family sees`() = app {
        assertEquals(HttpStatusCode.Created, create(values = values(" Cinema ", icon = "bundled:cooking")).status)
        assertEquals(HttpStatusCode.OK, create().status)
        assertEquals(listOf("Cinema" to "bundled:cooking"), list("u1").rewards.map { it.title to it.iconName })

        val old = values(icon = "bundled:cooking")
        assertEquals(HttpStatusCode.OK, change(values("Big cinema", 40), seen = old).status)
        assertEquals(HttpStatusCode.OK, change(values("Big cinema", 40), seen = old).status) // a repeat
        assertEquals(HttpStatusCode.Conflict, change(values("Zoo", 10), seen = old).status)
        assertEquals(listOf("Big cinema" to 40), list().rewards.map { it.title to it.pointCost })

        assertEquals(HttpStatusCode.NoContent, remove().status)
        assertEquals(HttpStatusCode.NotFound, remove().status)
        assertEquals(HttpStatusCode.NotFound, create().status) // a late retry does not bring it back
        assertEquals(emptyList(), list().rewards)
        assertEquals(listOf("CREATED" to "p1", "CHANGED" to "p1", "REMOVED" to "p1"), audit())
    }

    @Test
    fun `invalid values get 400 with their fields and are not stored`() = app {
        suspend fun fields(response: HttpResponse) = response.error().validationErrors.orEmpty().associate { it.field to it.errorCode }

        val bad = create(values = values(title = "50 %", cost = 0, description = "x".repeat(256), icon = "/photo.jpg"))
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals(
            mapOf("title" to "INVALID_CHARACTERS", "description" to "TOO_LONG", "pointCost" to "ZERO", "iconName" to "NOT_A_PRESET"),
            fields(bad)
        )
        assertEquals(mapOf("pointCost" to "TOO_HIGH"), fields(create(values = values(cost = 10_001))))
        assertEquals(mapOf("id" to "TOO_LONG"), fields(create(id = "x".repeat(51))))
        assertEquals(emptyList(), list().rewards)

        create()
        assertEquals(mapOf("title" to "EMPTY"), fields(change(values(title = " "), seen = values())))
        assertEquals(mapOf("id" to "BLANK"), fields(ask(" ")))
    }

    @Test
    fun `children and other families cannot manage rewards or decide`() = app {
        create()
        ask("q1")

        assertEquals(HttpStatusCode.Forbidden, create("r2", user = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, change(values("Zoo"), values(), user = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, remove("u1").status)
        assertEquals(HttpStatusCode.Forbidden, close("q1", "APPROVED", user = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, close("q1", "DECLINED", user = "u1").status)

        for (stranger in listOf("p2", "v1")) {
            assertEquals(HttpStatusCode.Forbidden, client.get("/family/f1/rewards") { bearerAuth(fixture.session(stranger)) }.status)
            assertEquals(HttpStatusCode.Forbidden, create("r3", user = stranger).status)
            assertEquals(HttpStatusCode.Forbidden, ask("q2", user = stranger).status)
            assertEquals(HttpStatusCode.Forbidden, close("q1", "APPROVED", user = stranger).status)
        }
        // In their own family the ids of f1 do not exist.
        assertEquals(HttpStatusCode.NotFound, change(values("Zoo"), values(), user = "p2", family = "f2").status)
        assertEquals(HttpStatusCode.NotFound, remove("p2", family = "f2").status)
        assertEquals(HttpStatusCode.NotFound, ask("q2", user = "v1", family = "f2").status)
        assertEquals(HttpStatusCode.NotFound, close("q1", "APPROVED", user = "p2", family = "f2").status)
        assertEquals(HttpStatusCode.Conflict, create("r1", user = "p2", family = "f2").status)

        assertEquals(HttpStatusCode.Forbidden, client.get("/family/f1/rewards") { bearerAuth(fixture.device()) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/family/f1/rewards").status)
        assertEquals(RewardRequestStatus.OPEN, list().requests.single().status)
        assertEquals(50, balance())
    }

    @Test
    fun `a child asks only for themselves and sees only their own requests`() = app {
        points("u2-start", 50, user = "u2")
        create()

        assertEquals(HttpStatusCode.Created, ask("q1", "u1").status)
        assertEquals(HttpStatusCode.Created, ask("q2", "u2").status)
        assertEquals(HttpStatusCode.Forbidden, ask("q3", "p1").status)

        assertEquals(listOf("q1" to "u1"), list("u1").requests.map { it.id to it.userId })
        assertEquals(listOf("q2" to "u2"), list("u2").requests.map { it.id to it.userId })
        assertEquals(setOf("q1", "q2"), list("p1").requests.map { it.id }.toSet())
        assertEquals(HttpStatusCode.NotFound, close("q2", "CANCELLED", user = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, close("q1", "CANCELLED", user = "p1").status)
    }

    @Test
    fun `open requests reserve points until they are closed`() = app {
        create()

        assertEquals(HttpStatusCode.Created, ask("q1").status)
        assertEquals(HttpStatusCode.OK, ask("q1").status) // a retry reserves nothing more
        val refused = ask("q2")
        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertEquals("NOT_ENOUGH_POINTS", refused.error().code)

        assertEquals(HttpStatusCode.OK, close("q1", "CANCELLED", user = "u1").status)
        assertEquals(HttpStatusCode.Created, ask("q2").status)
        assertEquals(HttpStatusCode.OK, close("q2", "DECLINED").status)
        assertEquals(HttpStatusCode.Created, ask("q3").status)

        assertEquals(50, balance())
        assertEquals(emptyList(), redemptions())
    }

    @Test
    fun `several open requests share the balance and each can be approved`() = app {
        create(values = values(cost = 20))

        assertEquals(HttpStatusCode.Created, ask("q1", seenCost = 20).status)
        assertEquals(HttpStatusCode.Created, ask("q2", seenCost = 20).status)
        assertEquals("NOT_ENOUGH_POINTS", ask("q3", seenCost = 20).error().code)

        // The other open request does not block an approval: the balance counts, not what is still available.
        assertEquals(HttpStatusCode.OK, close("q1", "APPROVED").status)
        assertEquals(HttpStatusCode.OK, close("q2", "APPROVED").status)
        assertEquals(10, balance())
        assertEquals(listOf(-20, -20), redemptions().map { it.amount })
    }

    @Test
    fun `after a penalty only the requests the balance covers are approved`() = app {
        create(values = values(cost = 20))
        ask("q1", seenCost = 20)
        ask("q2", seenCost = 20)
        points("penalty", -15)

        assertEquals(HttpStatusCode.OK, close("q1", "APPROVED").status)
        assertEquals("NOT_ENOUGH_POINTS", close("q2", "APPROVED").error().code)

        assertEquals(15, balance())
        assertEquals(RewardRequestStatus.OPEN, list().requests.single { it.id == "q2" }.status)
    }

    @Test
    fun `an approval takes the points once - also when repeated`() = app {
        create()
        ask("q1")
        now = 200L

        repeat(2) { assertEquals(HttpStatusCode.OK, close("q1", "APPROVED").status) }

        assertEquals(listOf(Transaction("q1", "f1", "u1", "p1", -30, TransactionType.REDEMPTION, 200L, "Cinema")), redemptions())
        assertEquals(20, balance())
        assertEquals(HttpStatusCode.Conflict, close("q1", "DECLINED").status)
        assertEquals(HttpStatusCode.Conflict, close("q1", "CANCELLED", user = "u1").status)
        assertEquals(RewardRequestStatus.APPROVED, list().requests.single().status)
        assertEquals(listOf("CREATED" to "p1", "REQUESTED" to "u1", "APPROVED" to "p1"), audit())
    }

    @Test
    fun `a closed request cannot be approved or opened again`() = app {
        create()
        ask("q1")
        close("q1", "CANCELLED", user = "u1")

        assertEquals(HttpStatusCode.Conflict, close("q1", "APPROVED").status)
        assertEquals(HttpStatusCode.BadRequest, close("q1", "OPEN").status)
        assertEquals(50, balance())
    }

    @Test
    fun `a penalty after the request blocks the approval and leaves the request open`() = app {
        create()
        ask("q1")
        points("penalty", -25)

        val refused = close("q1", "APPROVED")
        assertEquals("NOT_ENOUGH_POINTS", refused.error().code)
        assertEquals(RewardRequestStatus.OPEN, list().requests.single().status)
        assertEquals(25, balance())

        points("bonus", 5)
        assertEquals(HttpStatusCode.OK, close("q1", "APPROVED").status)
        assertEquals(0, balance())
    }

    @Test
    fun `the price at the time of the request counts`() = app {
        create()
        assertEquals(HttpStatusCode.Conflict, ask("q0", seenCost = 20).status)
        ask("q1")
        change(values("Zoo", 45), seen = values())
        remove()

        assertEquals(HttpStatusCode.OK, close("q1", "APPROVED").status)

        assertEquals(listOf(-30 to "Cinema"), redemptions().map { it.amount to it.note })
        assertEquals(HttpStatusCode.NotFound, ask("q2", seenCost = 45).status)
    }

    @Test
    fun `parallel requests never reserve more than the balance`() = app {
        create()

        val answers = coroutineScope { (1..8).map { n -> async(Dispatchers.IO) { ask("q$n").status } }.awaitAll() }

        assertEquals(1, answers.count { it == HttpStatusCode.Created })
        assertEquals(7, answers.count { it == HttpStatusCode.BadRequest })
        assertEquals(1, list().requests.size)
    }

    @Test
    fun `parallel approvals take the points once`() = app {
        create()
        ask("q1")

        val answers = coroutineScope { (1..8).map { async(Dispatchers.IO) { close("q1", "APPROVED").status } }.awaitAll() }

        assertEquals(setOf(HttpStatusCode.OK), answers.toSet())
        assertEquals(20, balance())
    }

    @Test
    fun `an id the ledger already uses cannot get a reward for free`() = app {
        create()
        assertEquals(HttpStatusCode.Conflict, ask("start").status)

        // Recorded between the request and the approval.
        ask("q1")
        points("q1", 5)
        assertEquals(HttpStatusCode.Conflict, close("q1", "APPROVED").status)
        assertEquals(RewardRequestStatus.OPEN, list().requests.single().status)
        assertEquals(55, balance())
    }

    @Test
    fun `a request cannot take the id of a chore and swallow its penalty`() = app {
        val chores = SqlChoreRepository()
        chores.createChore(
            Chore("c1", "f1", "Dishes", null, 10, ChoreStatus.PENDING, "u1", "p1", 1L, 1L, activeWindowStart = 0, activeWindowEnd = 60, penalty = 40),
            "p1"
        )
        create(values = values(cost = 1))

        assertEquals(HttpStatusCode.Conflict, ask("c1", seenCost = 1).status)
        assertEquals(HttpStatusCode.NotFound, close("c1", "APPROVED").status)
        chores.updateChoreStatus("c1", "f1", ChoreStatus.REJECTED, "p1", null, true)

        assertEquals(10, balance())
        assertEquals(emptyList(), list().requests)
    }

    @Test
    fun `a request id that means something in a URL or is derived from another id gets 400`() = app {
        create()

        for (id in listOf("q1?", "a/b", "q1#", "t1_2026-12-29", "start_back")) {
            val refused = ask(id)
            assertEquals(HttpStatusCode.BadRequest, refused.status, id)
            assertEquals(listOf("id" to "INVALID_CHARACTERS"), refused.error().validationErrors.orEmpty().map { it.field to it.errorCode }, id)
        }
        assertEquals(emptyList(), list().requests)
    }

    @Test
    fun `an approved reward does not reserve its price a second time`() = app {
        create(values = values(cost = 25))
        ask("q1", seenCost = 25)
        close("q1", "APPROVED")

        assertEquals(HttpStatusCode.Created, ask("q2", seenCost = 25).status)
        assertEquals(25, balance())
    }

    @Test
    fun `the ledger route takes no redemption`() = app {
        val response = client.post("/f1/transactions") {
            bearerAuth(fixture.session("p1")); contentType(ContentType.Application.Json)
            setBody("""{"id":"t1","familyId":"f1","userId":"u1","adminId":"p1","amount":-30,"type":"REDEMPTION","timestamp":1,"note":"Cinema"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(50, balance())
    }

    @Test
    fun `changes are announced without details - an approval after its ledger entry`() = app {
        create()
        val wsClient = createClient { install(WebSockets) }
        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("u2")) }) {
            suspend fun next() = withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() }
            assertEquals("""{"event":"SUBSCRIBED"}""", next())

            ask("q1")
            assertEquals("""{"event":"REWARDS_CHANGED"}""", next())
            close("q1", "APPROVED")
            assertEquals(listOf("""{"event":"LEDGER_CHANGED"}""", """{"event":"REWARDS_CHANGED"}"""), listOf(next(), next()))
        }
    }

    @Test
    fun `the empty rewards table of an older server is extended`() = app {
        transaction {
            SchemaUtils.drop(RewardsTable, RewardRequestsTable, RewardAuditTable)
            exec(
                "CREATE TABLE rewards (id VARCHAR(50) NOT NULL PRIMARY KEY, family_id VARCHAR(50) NOT NULL, title VARCHAR(100) NOT NULL, " +
                    "description VARCHAR(255) NOT NULL, point_cost INT NOT NULL)"
            )
            SchemaUtils.createMissingTablesAndColumns(RewardsTable, RewardRequestsTable, RewardAuditTable)
        }

        assertEquals(HttpStatusCode.Created, create().status)
        assertEquals(HttpStatusCode.Created, ask("q1").status)
        assertEquals(listOf("Cinema"), list().rewards.map { it.title })
    }
}
