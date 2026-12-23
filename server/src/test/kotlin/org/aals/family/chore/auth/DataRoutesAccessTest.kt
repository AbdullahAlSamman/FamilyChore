package org.aals.family.chore.auth

import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.aals.family.chore.chore.toDto
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.behavior.behaviorRoutes
import kotlinx.serialization.json.Json
import org.aals.family.chore.chore.ChoreScheduler
import org.aals.family.chore.chore.choreRoutes
import org.aals.family.chore.chore.photoProofRoutes
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.chore.sync.choreSyncRoutes
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.repository.SqlBehaviorRepository
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import org.aals.family.chore.transaction.transactionRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import io.ktor.server.websocket.WebSockets as ServerWebSockets

/** T40: chore, proof, image, transaction and WebSocket routes need a token of the family and the right role. */
class DataRoutesAccessTest {

    private val testDir = File("data_test_data_routes_access")
    private val fixture = TestFamilies()
    private val chores = SqlChoreRepository()
    private val transactions = SqlTransactionRepository()
    private lateinit var storage: LocalDiskFileStorage
    private val sessions = ChoreSessionManager()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable, TransactionsTable) }
        fixture.insert()
        storage = LocalDiskFileStorage(File(testDir, "storage"))
        runBlocking {
            chores.createChore(chore("c1", assignedTo = "u1"), "p1")
            chores.createChore(chore("c2", assignedTo = "u2"), "p1")
            chores.createChore(chore("photo", assignedTo = "u1", requiresPhotoProof = true), "p1")
        }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun chore(id: String, assignedTo: String, requiresPhotoProof: Boolean = false) = Chore(
        id = id, familyId = "f1", name = "Dishes", description = null, points = 5,
        status = ChoreStatus.PENDING, assignedTo = assignedTo, createdBy = "p1",
        createdAt = 1L, updatedAt = 1L, requiresPhotoProof = requiresPhotoProof
    )

    private fun dataApp(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            install(ServerWebSockets)
            configureAuthentication(fixture.tokens, fixture.families)
            routing {
                choreRoutes(chores, fixture.families, sessions, storage, ChoreScheduler(chores, fixture.families, sessions))
                photoProofRoutes(chores, sessions, storage)
                transactionRoutes(transactions, fixture.families, SqlBehaviorRepository(), sessions)
                behaviorRoutes(SqlBehaviorRepository(), sessions)
                choreSyncRoutes(sessions)
                pairingRoutes(fixture.families, PairingManager(), fixture.tokens, PinAttemptLimiter(), sessions)
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.getWith(path: String, token: String?) =
        client.get(path) { token?.let { bearerAuth(it) } }

    private suspend fun ApplicationTestBuilder.createChore(token: String, createdBy: String = "p1", assignedTo: String = "u1") =
        client.post("/family/f1/chores") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(
                """{"id":"${UUID.randomUUID()}","familyId":"f1","name":"Dishes","description":null,"points":10,""" +
                    """"assignedTo":"$assignedTo","createdBy":"$createdBy"}"""
            )
        }

    private suspend fun ApplicationTestBuilder.setStatus(choreId: String, status: ChoreStatus, token: String, adminId: String? = null) =
        client.patch("/family/f1/chores/$choreId/status") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(UpdateChoreStatusRequest(choreId, "f1", status, adminId)))
        }

    private suspend fun ApplicationTestBuilder.uploadImage(path: String, token: String): HttpResponse =
        client.submitFormWithBinaryData(
            url = path,
            formData = formData {
                append("file", byteArrayOf(1, 2, 3), Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"photo.jpg\"")
                })
            },
            block = { bearerAuth(token) }
        )

    private suspend fun ApplicationTestBuilder.postTransaction(token: String, userId: String = "u1", adminId: String? = "p1") =
        client.post("/f1/transactions") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(
                Json.encodeToString(
                    Transaction(UUID.randomUUID().toString(), "f1", userId, adminId, 10, TransactionType.BONUS, 1L)
                )
            )
        }

    private fun status(choreId: String) = runBlocking { chores.getChoreById(choreId) }!!.status

    // Reads

    @Test
    fun `chore list needs a user session of the family`() = dataApp {
        assertEquals(HttpStatusCode.Unauthorized, getWith("/family/f1/chores", null).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/family/f1/chores", fixture.session("p2")).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/family/f1/chores", fixture.device()).status)
        assertEquals(HttpStatusCode.OK, getWith("/family/f1/chores", fixture.session("u1")).status)
    }

    @Test
    fun `transaction list needs a user session of the family`() = dataApp {
        assertEquals(HttpStatusCode.Unauthorized, getWith("/f1/transactions", null).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/f1/transactions", fixture.session("p2")).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/f1/transactions", fixture.device()).status)
        assertEquals(HttpStatusCode.OK, getWith("/f1/transactions", fixture.session("u1")).status)
    }

    @Test
    fun `proof and image downloads need a user session of the family`() = dataApp {
        val fileId = Json.parseToJsonElement(uploadImage("/family/f1/chores/photo/proof", fixture.session("u1")).bodyAsText())
            .jsonObject.getValue("fileId").jsonPrimitive.content
        val proofPath = "/family/f1/chores/photo/proof/${fileId.removePrefix("f1/photo/")}"

        assertEquals(HttpStatusCode.Unauthorized, getWith(proofPath, null).status)
        assertEquals(HttpStatusCode.Forbidden, getWith(proofPath, fixture.session("p2")).status)
        assertEquals(HttpStatusCode.Forbidden, getWith(proofPath, fixture.device()).status)
        assertEquals(HttpStatusCode.OK, getWith(proofPath, fixture.session("p1")).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/family/f1/chores/c1/image", fixture.device()).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/family/f1/chores/c1/image", fixture.session("p2")).status)
    }

    @Test
    fun `a child reads only their own points and a parent everyone's`() = dataApp {
        for (child in listOf("u1", "u2")) postTransaction(fixture.session("p1"), userId = child)
        suspend fun owners(user: String, query: String = "") =
            Json.decodeFromString<List<Transaction>>(getWith("/f1/transactions$query", fixture.session(user)).bodyAsText()).map { it.userId }

        assertEquals(listOf("u1"), owners("u1"))
        assertEquals(listOf("u1"), owners("u1", "?userId=u1"))
        assertEquals(setOf("u1", "u2"), owners("p1").toSet())
        assertEquals(listOf("u2"), owners("p1", "?userId=u2"))
        assertEquals(HttpStatusCode.Forbidden, getWith("/f1/transactions?userId=u2", fixture.session("u1")).status)
    }

    @Test
    fun `a child downloads only their own proofs`() = dataApp {
        val fileId = Json.parseToJsonElement(uploadImage("/family/f1/chores/photo/proof", fixture.session("u1")).bodyAsText())
            .jsonObject.getValue("fileId").jsonPrimitive.content
        val proofPath = "/family/f1/chores/photo/proof/${fileId.removePrefix("f1/photo/")}"

        assertEquals(HttpStatusCode.OK, getWith(proofPath, fixture.session("u1")).status)
        assertEquals(HttpStatusCode.OK, getWith(proofPath, fixture.session("p1")).status)
        assertEquals(HttpStatusCode.Forbidden, getWith(proofPath, fixture.session("u2")).status)
        assertEquals(HttpStatusCode.NotFound, getWith("/family/f1/chores/gone/proof/a.jpg", fixture.session("u1")).status)
    }

    // Chore create and image

    @Test
    fun `only the signed-in parent creates chores as themselves`() = dataApp {
        assertEquals(HttpStatusCode.Forbidden, createChore(fixture.session("u1"), createdBy = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, createChore(fixture.device()).status)
        assertEquals(HttpStatusCode.Forbidden, createChore(fixture.session("p2")).status)
        // A parent cannot create in another parent's name.
        assertEquals(HttpStatusCode.Forbidden, createChore(fixture.session("p1"), createdBy = "p9").status)

        assertEquals(HttpStatusCode.Created, createChore(fixture.session("p1")).status)
    }

    @Test
    fun `a chore cannot be assigned outside the family`() = dataApp {
        val response = createChore(fixture.session("p1"), assignedTo = "v1")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("NOT_IN_FAMILY"))
    }

    @Test
    fun `only a parent uploads a chore image`() = dataApp {
        assertEquals(HttpStatusCode.Forbidden, uploadImage("/family/f1/chores/c1/image", fixture.session("u1")).status)
        assertEquals(HttpStatusCode.OK, uploadImage("/family/f1/chores/c1/image", fixture.session("p1")).status)
    }

    // Status changes

    @Test
    fun `a child submits their own chore but cannot approve it`() = dataApp {
        val child = fixture.session("u1")

        assertEquals(HttpStatusCode.OK, setStatus("c1", ChoreStatus.PENDING_APPROVAL, child).status)
        assertEquals(HttpStatusCode.Forbidden, setStatus("c1", ChoreStatus.APPROVED, child, adminId = "p1").status)
        assertEquals(ChoreStatus.PENDING_APPROVAL, status("c1"))
    }

    @Test
    fun `a child cannot change a sibling's chore or reject their own`() = dataApp {
        val child = fixture.session("u1")

        assertEquals(HttpStatusCode.Forbidden, setStatus("c2", ChoreStatus.PENDING_APPROVAL, child).status)
        assertEquals(HttpStatusCode.Forbidden, setStatus("c1", ChoreStatus.REJECTED, child).status)
        assertEquals(ChoreStatus.PENDING, status("c2"))
        assertEquals(ChoreStatus.PENDING, status("c1"))
    }

    @Test
    fun `a device credential alone cannot change a status`() = dataApp {
        assertEquals(HttpStatusCode.Forbidden, setStatus("c1", ChoreStatus.IN_PROGRESS, fixture.device()).status)
    }

    @Test
    fun `a parent approves and is recorded as the decider whatever the body says`() = dataApp {
        uploadImage("/family/f1/chores/photo/proof", fixture.session("u1"))

        assertEquals(HttpStatusCode.OK, setStatus("photo", ChoreStatus.APPROVED, fixture.session("p1"), adminId = "u1").status)

        assertEquals(ChoreStatus.APPROVED, status("photo"))
        assertEquals("p1", transaction { ChoreProofsTable.selectAll().single()[ChoreProofsTable.decidedBy] })
    }

    // Proof upload

    @Test
    fun `only the assignee uploads proof`() = dataApp {
        assertEquals(HttpStatusCode.Forbidden, uploadImage("/family/f1/chores/photo/proof", fixture.session("u2")).status)
        assertEquals(HttpStatusCode.Forbidden, uploadImage("/family/f1/chores/photo/proof", fixture.session("p1")).status)
        assertEquals(HttpStatusCode.Created, uploadImage("/family/f1/chores/photo/proof", fixture.session("u1")).status)
    }

    // Transactions

    @Test
    fun `only a parent of the family records points`() = dataApp {
        assertEquals(HttpStatusCode.Forbidden, postTransaction(fixture.session("u1")).status)
        assertEquals(HttpStatusCode.Forbidden, postTransaction(fixture.device()).status)
        assertEquals(HttpStatusCode.Forbidden, postTransaction(fixture.session("p2")).status)
        assertTrue(runBlocking { transactions.getTransactionsForFamily("f1") }.isEmpty())
    }

    @Test
    fun `points go only to a member of the family and name the caller as approver`() = dataApp {
        val outsider = postTransaction(fixture.session("p1"), userId = "v1")
        assertEquals(HttpStatusCode.BadRequest, outsider.status)
        assertTrue(outsider.bodyAsText().contains("NOT_IN_FAMILY"))

        assertEquals(HttpStatusCode.Created, postTransaction(fixture.session("p1"), adminId = "u1").status)

        assertEquals("p1", runBlocking { transactions.getTransactionsForFamily("f1") }.single().adminId)
    }

    // WebSocket

    @Test
    fun `chore WebSocket needs a user session of the family`() = dataApp {
        val wsClient = createClient { install(WebSockets) }

        val unauthenticated = runCatching { wsClient.webSocket("/family/f1/chores/ws") {} }
        assertTrue(unauthenticated.isFailure)

        var otherFamilyClose: CloseReason? = null
        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("p2")) }) {
            otherFamilyClose = closeReason.await()
        }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, otherFamilyClose?.code)

        var deviceClose: CloseReason? = null
        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.device()) }) {
            deviceClose = closeReason.await()
        }
        assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, deviceClose?.code)

        // A signed-in member is registered for updates: a broadcast reaches them.
        val update = runBlocking { chores.getChoreById("c1") }!!.toDto()
        var received: String? = null
        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("u1")) }) {
            received = withTimeout(5_000) {
                assertEquals(SUBSCRIBED, (incoming.receive() as Frame.Text).readText())
                // Registered by then: a change made right after it arrives.
                sessions.broadcastChoreUpdate("f1", update)
                (incoming.receive() as Frame.Text).readText()
            }
        }
        assertTrue(received.orEmpty().contains("\"c1\""))
    }

    @Test
    fun `an approval and behavior points announce a ledger change after the chore`() = dataApp {
        runBlocking { chores.updateChoreStatus("c1", "f1", ChoreStatus.PENDING_APPROVAL, "u1") }
        val parent = fixture.session("p1")
        val wsClient = createClient { install(WebSockets) }

        val frames = mutableListOf<String>()
        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("u1")) }) {
            suspend fun next() = withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() }
            assertEquals(SUBSCRIBED, next())

            client.patch("/family/f1/chores/c1/status") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody("""{"choreId":"c1","familyId":"f1","newStatus":"APPROVED"}""")
            }
            while (frames.lastOrNull()?.contains("LEDGER_CHANGED") != true) frames += next()

            client.post("/f1/transactions") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody(
                    """{"id":"t1","familyId":"f1","userId":"u1","adminId":"p1","amount":5,"type":"BONUS","timestamp":1,"note":"Kind"}"""
                )
            }
            frames += next()
        }

        val (approved, ledger, points) = frames.takeLast(3)
        assertTrue(approved.contains("\"APPROVED\""))
        assertEquals("""{"event":"LEDGER_CHANGED"}""", ledger)
        assertEquals(ledger, points)
    }

    @Test
    fun `an added member and a changed PIN setting are announced`() = dataApp {
        val parent = fixture.session("p1")
        val wsClient = createClient { install(WebSockets) }

        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("u1")) }) {
            suspend fun next() = withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() }
            assertEquals(SUBSCRIBED, next())

            val expected = """{"event":"MEMBERS_CHANGED"}"""
            client.post("/auth/family/f1/user") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody("""{"nickname":"Omar","role":"CHILD","requiresPin":false}""")
            }
            assertEquals(expected, next())
            client.patch("/auth/user/u2/settings") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody("""{"requiresPin":false}""")
            }
            assertEquals(expected, next())
        }
    }

    @Test
    fun `each change of the behavior list is announced`() = dataApp {
        val parent = fixture.session("p1")
        val wsClient = createClient { install(WebSockets) }

        wsClient.webSocket("/family/f1/chores/ws", request = { bearerAuth(fixture.session("p1")) }) {
            suspend fun next() = withTimeout(5_000) { (incoming.receive() as Frame.Text).readText() }
            assertEquals(SUBSCRIBED, next())

            val expected = """{"event":"BEHAVIORS_CHANGED"}"""
            client.post("/family/f1/behaviors") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody("""{"id":"b1","name":"Sharing","points":5}""")
            }
            assertEquals(expected, next())
            client.patch("/family/f1/behaviors/b1") {
                bearerAuth(parent)
                contentType(ContentType.Application.Json)
                setBody("""{"name":"Sharing","points":8,"seenName":"Sharing","seenPoints":5}""")
            }
            assertEquals(expected, next())
            client.delete("/family/f1/behaviors/b1") { bearerAuth(parent) }
            assertEquals(expected, next())
        }
    }
}

private const val SUBSCRIBED = """{"event":"SUBSCRIBED"}"""
