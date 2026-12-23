package org.aals.family.chore.behavior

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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.data.remote.dto.BehaviorsResponse
import org.aals.family.chore.core.data.remote.dto.ErrorResponse
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.usecase.behaviorTransaction
import org.aals.family.chore.core.domain.usecase.giveBackTransaction
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.repository.SqlBehaviorRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.transaction.transactionRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The behavior list routes, and what the ledger route accepts for behavior points. */
class BehaviorRoutesTest {

    private val testDir = File("data_test_behavior_routes")
    private val fixture = TestFamilies()
    private val behaviors = SqlBehaviorRepository()
    private val transactions = SqlTransactionRepository()
    private val sessions = ChoreSessionManager()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, TransactionsTable) }
        fixture.insert()
        runBlocking { behaviors.addBehavior(LYING, "p1") }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    /** The server's clock, whose time every entry gets. */
    private var now = 100L

    private fun app(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            configureAuthentication(fixture.tokens, fixture.families)
            routing {
                behaviorRoutes(behaviors, sessions)
                transactionRoutes(transactions, fixture.families, behaviors, sessions) { now }
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.create(body: String, user: String = "p1", family: String = "f1") =
        client.post("/family/$family/behaviors") { bearerAuth(fixture.session(user)); contentType(ContentType.Application.Json); setBody(body) }

    private suspend fun ApplicationTestBuilder.change(body: String) = client.patch("/family/f1/behaviors/b1") {
        bearerAuth(fixture.session("p1")); contentType(ContentType.Application.Json); setBody(body)
    }

    private suspend fun ApplicationTestBuilder.record(entry: Transaction) =
        client.post("/f1/transactions") {
            bearerAuth(fixture.session("p1")); contentType(ContentType.Application.Json); setBody(Json.encodeToString(Transaction.serializer(), entry))
        }

    private suspend fun ApplicationTestBuilder.list(user: String = "p1") =
        Json.decodeFromString<BehaviorsResponse>(client.get("/family/f1/behaviors") { bearerAuth(fixture.session(user)) }.bodyAsText()).behaviors

    private suspend fun HttpResponse.errorFields() =
        Json.decodeFromString<ErrorResponse>(bodyAsText()).validationErrors.orEmpty().associate { it.field to it.errorCode }

    @Test
    fun `a parent adds - changes and removes a behavior`() = app {
        assertEquals(HttpStatusCode.Created, create("""{"id":"b1","name":" Sharing toys ","points":5}""").status)
        assertEquals(listOf("Lying" to -5, "Sharing toys" to 5), list().map { it.name to it.points })

        assertEquals(HttpStatusCode.OK, change("""{"name":"Sharing","points":8,"seenName":"Sharing toys","seenPoints":5}""").status)
        assertEquals(listOf("Lying" to -5, "Sharing" to 8), list().map { it.name to it.points })

        assertEquals(HttpStatusCode.NoContent, client.delete("/family/f1/behaviors/b1") { bearerAuth(fixture.session("p1")) }.status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/family/f1/behaviors/b1") { bearerAuth(fixture.session("p1")) }.status)
        assertEquals(listOf("Lying"), list().map { it.name })
    }

    @Test
    fun `an edit of outdated values gets 409 - its repeat and an edit of the new values do not`() = app {
        create("""{"id":"b1","name":"Sharing","points":5}""")
        val rename = """{"name":"Sharing toys","points":5,"seenName":"Sharing","seenPoints":5}"""
        assertEquals(HttpStatusCode.OK, change(rename).status)
        assertEquals(HttpStatusCode.OK, change(rename).status)

        assertEquals(HttpStatusCode.Conflict, change("""{"name":"Sharing","points":8,"seenName":"Sharing","seenPoints":5}""").status)
        assertEquals(listOf("Lying" to -5, "Sharing toys" to 5), list().map { it.name to it.points })

        assertEquals(HttpStatusCode.OK, change("""{"name":"Sharing toys","points":8,"seenName":"Sharing toys","seenPoints":5}""").status)
        assertEquals(listOf("Lying" to -5, "Sharing toys" to 8), list().map { it.name to it.points })
    }

    @Test
    fun `a repeated create adds nothing and an id of another family is refused`() = app {
        val body = """{"id":"b1","name":"Sharing","points":5}"""
        create(body)
        assertEquals(HttpStatusCode.OK, create(body).status)
        assertEquals(2, list().size)
        assertEquals(HttpStatusCode.Conflict, create(body, user = "p2", family = "f2").status)
    }

    @Test
    fun `a repeated create does not bring a removed behavior back`() = app {
        val body = """{"id":"b1","name":"Sharing","points":5}"""
        create(body)
        behaviors.removeBehavior("f1", "b1", "p1")

        assertEquals(HttpStatusCode.NotFound, create(body).status)
        assertEquals(listOf("Lying"), list().map { it.name })
    }

    @Test
    fun `children and other families get 403`() = app {
        assertEquals(HttpStatusCode.Forbidden, client.get("/family/f1/behaviors") { bearerAuth(fixture.session("u1")) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/family/f1/behaviors") { bearerAuth(fixture.session("p2")) }.status)
        assertEquals(HttpStatusCode.Forbidden, create("""{"id":"b1","name":"Sharing","points":5}""", user = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, client.delete("/family/f1/behaviors/lying") { bearerAuth(fixture.session("u1")) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/family/f1/behaviors").status)
    }

    @Test
    fun `invalid behaviors get 400 with each field`() = app {
        val response = create("""{"id":"b1","name":"No1","points":0}""")
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(mapOf("name" to "INVALID_CHARACTERS", "points" to "ZERO"), response.errorFields())
    }

    @Test
    fun `behavior points keep the note - and are given back once`() = app {
        val deduction = behaviorTransaction(LYING, "u1", "p1", "About homework", 10L)
        assertEquals(HttpStatusCode.Created, record(deduction).status)
        now = 200L
        val giveBack = giveBackTransaction(deduction, "p1", "Told the truth", 20L)!!
        assertEquals(HttpStatusCode.Created, record(giveBack).status)
        assertEquals(HttpStatusCode.OK, record(giveBack).status)

        val recorded = listOf(giveBack.copy(timestamp = 200L), deduction.copy(timestamp = 100L))
        assertEquals(recorded, transactions.getTransactionsForUser("u1", "f1"))
        assertEquals(0, fixture.families.getUser("u1")?.points)
    }

    @Test
    fun `points from before behavior ids are given back once`() = app {
        val old = Transaction("old", "f1", "u1", "p1", -10, TransactionType.PENALTY, 1L, "Rudeness")
        record(old)
        val giveBack = giveBackTransaction(old, "p1", null, 20L)!!

        assertEquals(HttpStatusCode.Created, record(giveBack).status)
        assertEquals(HttpStatusCode.OK, record(giveBack).status)
        assertEquals(HttpStatusCode.BadRequest, record(giveBack.copy(note = "Politeness", id = "x")).status)
        assertEquals(0, fixture.families.getUser("u1")?.points)
    }

    @Test
    fun `points are not given back without their deduction`() = app {
        val deduction = behaviorTransaction(LYING, "u1", "p1", null, 10L)
        val giveBack = giveBackTransaction(deduction, "p1", null, 20L)!!
        assertEquals(mapOf("revertsId" to "NO_SUCH_DEDUCTION"), record(giveBack).errorFields())

        record(deduction)
        assertEquals(HttpStatusCode.BadRequest, record(giveBack.copy(amount = 50)).status)
        assertEquals(HttpStatusCode.BadRequest, record(giveBack.copy(userId = "u2")).status)
        assertEquals(HttpStatusCode.BadRequest, record(giveBack.copy(id = "other")).status)
        assertEquals(-5, fixture.families.getUser("u1")?.points)
    }

    @Test
    fun `points for a removed behavior are still recorded but not for an unknown one`() = app {
        behaviors.removeBehavior("f1", LYING.id, "p1")
        assertEquals(HttpStatusCode.Created, record(behaviorTransaction(LYING, "u1", "p1", null, 10L)).status)
        assertEquals(
            mapOf("behaviorId" to "NOT_IN_FAMILY"),
            record(behaviorTransaction(LYING.copy(id = "unknown"), "u1", "p1", null, 10L)).errorFields()
        )
    }

    @Test
    fun `texts and amounts that do not fit get 400 instead of 500`() = app {
        val entry = behaviorTransaction(LYING, "u1", "p1", "x".repeat(401), 10L).copy(amount = 1001)
        val response = record(entry)
        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals(mapOf("comment" to "TOO_LONG", "amount" to "TOO_HIGH", "type" to "WRONG_TYPE"), response.errorFields())
    }

    @Test
    fun `a chore entry of an older app may have digits in its note`() = app {
        val entry = Transaction("c1", "f1", "u1", "p1", 5, TransactionType.BONUS, 1L, "Chore Approved: Room 2")
        assertEquals(HttpStatusCode.Created, record(entry).status)
    }

    private companion object {
        val LYING = BehaviorItem("lying", "f1", "Lying", -5, 1L)
    }
}
