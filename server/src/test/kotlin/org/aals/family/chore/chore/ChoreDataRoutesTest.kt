package org.aals.family.chore.chore

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.data.remote.dto.OUTSIDE_TIME_WINDOW
import org.aals.family.chore.core.data.remote.dto.SERVER_RECORDS_POINTS_HEADER
import org.aals.family.chore.core.data.remote.dto.UpdateChoreIconRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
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
import java.net.URI
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T39: what the chore status, image, proof and transaction routes do for an allowed caller.
 * Who is allowed is covered by `DataRoutesAccessTest`.
 */
class ChoreDataRoutesTest {

    private val testDir = File("data_test_chore_data_routes")
    private val fixture = TestFamilies()
    private val chores = SqlChoreRepository()
    private val transactions = SqlTransactionRepository()
    private lateinit var storage: LocalDiskFileStorage
    private var now = System.currentTimeMillis()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable, TransactionsTable) }
        fixture.insert()
        storage = LocalDiskFileStorage(File(testDir, "storage"))
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun insertChore(id: String = "c1", change: Chore.() -> Chore = { this }) = runBlocking {
        chores.createChore(
            Chore(
                id = id, familyId = "f1", name = "Dishes", description = null, points = 5, penalty = 3,
                status = ChoreStatus.PENDING, assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L
            ).change(),
            actorId = "p1"
        )
    }

    private fun chore(id: String = "c1") = runBlocking { chores.getChoreById(id) }!!

    private fun ledger() = runBlocking { transactions.getTransactionsForFamily("f1") }.map { it.id to it.amount }

    private fun auditActors(action: String) = transaction {
        ChoreAuditTable.selectAll().map { it }.filter { it[ChoreAuditTable.action] == action }.map { it[ChoreAuditTable.actorId] }
    }

    private fun storedFiles() = File(testDir, "storage").walk().filter { it.isFile }.count()

    private fun dataApp(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { dataRoutes() }
        block()
    }

    private fun Application.dataRoutes() {
        val sessions = ChoreSessionManager()
        install(ContentNegotiation) { json() }
        configureAuthentication(fixture.tokens, fixture.families)
        routing {
            choreRoutes(chores, fixture.families, sessions, storage, ChoreScheduler(chores, fixture.families, sessions)) { now }
            photoProofRoutes(chores, sessions, storage) { now }
            transactionRoutes(transactions, fixture.families, SqlBehaviorRepository(), sessions) { now }
        }
    }

    private suspend fun ApplicationTestBuilder.setStatus(
        status: ChoreStatus, userId: String, choreId: String = "c1", olderApp: Boolean = false
    ) =
        client.patch("/family/f1/chores/$choreId/status") {
            if (!olderApp) header(SERVER_RECORDS_POINTS_HEADER, "true")
            bearerAuth(fixture.session(userId))
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(UpdateChoreStatusRequest(choreId, "f1", status)))
        }.status

    /** Uploads [files] (content to content type) in one request. */
    private suspend fun ApplicationTestBuilder.upload(
        kind: String,
        userId: String,
        vararg files: Pair<ByteArray, String> = arrayOf(PHOTO to "image/jpeg"),
        choreId: String = "c1",
    ): HttpResponse = client.submitFormWithBinaryData(
        url = "/family/f1/chores/$choreId/$kind",
        formData = formData {
            files.forEach { (bytes, type) ->
                append("file", bytes, Headers.build {
                    append(HttpHeaders.ContentType, type)
                    append(HttpHeaders.ContentDisposition, "filename=\"photo.jpg\"")
                })
            }
        },
        block = { bearerAuth(fixture.session(userId)) }
    )

    private suspend fun ApplicationTestBuilder.getImage(choreId: String = "c1") =
        client.get("/family/f1/chores/$choreId/image") { bearerAuth(fixture.session("u1")) }

    // Status

    @Test
    fun `an approval sent twice records the points once`() = dataApp {
        insertChore { copy(status = ChoreStatus.PENDING_APPROVAL) }

        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.APPROVED, "p1"))
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.APPROVED, "p1"))

        assertEquals(listOf("c1" to 5), ledger())
        assertEquals(listOf("p1"), auditActors("STATUS_CHANGED"))
    }

    @Test
    fun `an app from before T39 that posts its own points gives them once`() = dataApp {
        insertChore { copy(status = ChoreStatus.PENDING_APPROVAL) }

        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.APPROVED, "p1", olderApp = true))
        assertEquals(emptyList(), ledger())
        client.post("/f1/transactions") {
            bearerAuth(fixture.session("p1"))
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(Transaction("random-id", "f1", "u1", "p1", 5, TransactionType.BONUS, 1L)))
        }
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.APPROVED, "p1")) // resent by an updated app

        assertEquals(listOf("random-id" to 5), ledger())
        assertEquals(listOf("p1"), auditActors("STATUS_CHANGED"))
    }

    @Test
    fun `a rejection records the penalty and a decline for another try does not`() = dataApp {
        insertChore { copy(status = ChoreStatus.PENDING_APPROVAL) }

        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.PENDING, "p1"))
        assertEquals(emptyList(), ledger())

        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.REJECTED, "p1"))
        assertEquals(listOf("c1" to -3), ledger())
    }

    @Test
    fun `an illegal status change gets 409 and changes nothing`() = dataApp {
        insertChore()
        insertChore("done") { copy(status = ChoreStatus.REJECTED) }

        assertEquals(HttpStatusCode.Conflict, setStatus(ChoreStatus.APPROVED, "p1"))
        assertEquals(HttpStatusCode.Conflict, setStatus(ChoreStatus.APPROVED, "p1", choreId = "done"))

        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(emptyList(), ledger())
    }

    @Test
    fun `a parent takes the penalty of a missed chore or excuses it`() = dataApp {
        insertChore { copy(penalty = 5) }
        insertChore("excused") { copy(penalty = 5) }

        assertEquals(HttpStatusCode.Forbidden, setStatus(ChoreStatus.EXCUSED, "u1", choreId = "excused"))
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.REJECTED, "p1"))
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.EXCUSED, "p1", choreId = "excused"))

        assertEquals(ChoreStatus.EXCUSED, chore("excused").status)
        assertEquals(listOf("c1" to -5), ledger())
    }

    private fun today(hour: Int) =
        LocalDate.of(2026, 12, 14).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** A chore for 8 to 10 o'clock, created at 7. */
    private fun insertMorningChore(id: String = "c1", change: Chore.() -> Chore = { this }) = insertChore(id) {
        copy(activeWindowStart = 8 * 60, activeWindowEnd = 10 * 60, createdAt = today(7)).change()
    }

    @Test
    fun `the server's clock decides about a submission whatever time the app sends`() = dataApp {
        insertMorningChore()
        insertMorningChore("photo") { copy(requiresPhotoProof = true) }
        now = today(11)

        val late = client.patch("/family/f1/chores/c1/status") {
            bearerAuth(fixture.session("u1"))
            contentType(ContentType.Application.Json)
            setBody(
                """{"choreId":"c1","familyId":"f1","newStatus":"PENDING_APPROVAL","clientMinutesOfDay":540,"clientIsoDayOfWeek":1}"""
            )
        }
        assertEquals(HttpStatusCode.BadRequest, late.status)
        assertTrue(late.bodyAsText().contains(OUTSIDE_TIME_WINDOW))
        val latePhoto = upload("proof", "u1", choreId = "photo")
        assertEquals(HttpStatusCode.BadRequest, latePhoto.status)
        assertTrue(latePhoto.bodyAsText().contains(OUTSIDE_TIME_WINDOW))
        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(ChoreStatus.PENDING, chore("photo").status)

        now = today(9)
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.PENDING_APPROVAL, "u1"))
        assertEquals(HttpStatusCode.Created, upload("proof", "u1", choreId = "photo").status)
    }

    @Test
    fun `a decline takes the penalty only when the window is over by the server's clock`() = dataApp {
        insertMorningChore { copy(status = ChoreStatus.PENDING_APPROVAL) }
        insertMorningChore("late") { copy(status = ChoreStatus.PENDING_APPROVAL) }

        now = today(9) // the parent's phone is ahead
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.REJECTED, "p1"))
        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(emptyList(), ledger())

        now = today(11) // the parent's phone is behind
        assertEquals(HttpStatusCode.OK, setStatus(ChoreStatus.PENDING, "p1", choreId = "late"))
        assertEquals(ChoreStatus.REJECTED, chore("late").status)
        assertEquals(listOf("late" to -3), ledger())
    }

    @Test
    fun `a chore still open by the server's clock is not missed`() = dataApp {
        insertMorningChore()
        now = today(9)

        assertEquals(HttpStatusCode.Conflict, setStatus(ChoreStatus.REJECTED, "p1"))
        assertEquals(HttpStatusCode.Conflict, setStatus(ChoreStatus.EXCUSED, "p1"))

        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(emptyList(), ledger())
    }

    @Test
    fun `points carry the server's time`() = dataApp {
        now = today(9)
        client.post("/f1/transactions") {
            bearerAuth(fixture.session("p1"))
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(Transaction("t1", "f1", "u1", "p1", 5, TransactionType.BONUS, 1L)))
        }

        assertEquals(today(9), runBlocking { transactions.getTransactionsForFamily("f1") }.single().timestamp)
    }

    @Test
    fun `an unknown chore gets 404`() = dataApp {
        assertEquals(HttpStatusCode.NotFound, setStatus(ChoreStatus.APPROVED, "p1", choreId = "gone"))
        assertEquals(HttpStatusCode.NotFound, upload("image", "p1", choreId = "gone").status)
        assertEquals(HttpStatusCode.NotFound, upload("proof", "u1", choreId = "gone").status)
        assertEquals(HttpStatusCode.NotFound, getImage("gone").status)
    }

    @Test
    fun `a chore that needs a photo cannot be submitted without one`() = dataApp {
        insertChore { copy(requiresPhotoProof = true) }

        assertEquals(HttpStatusCode.BadRequest, setStatus(ChoreStatus.PENDING_APPROVAL, "u1"))

        assertEquals(ChoreStatus.PENDING, chore().status)
    }

    // Image

    @Test
    fun `a new image replaces the old one and its file`() = dataApp {
        insertChore()
        assertEquals(HttpStatusCode.NotFound, getImage().status) // none yet

        assertEquals(HttpStatusCode.OK, upload("image", "p1").status)
        val replacement = byteArrayOf(9, 9)
        assertEquals(HttpStatusCode.OK, upload("image", "p1", replacement to "image/jpeg").status)

        assertContentEquals(replacement, getImage().bodyAsBytes())
        assertEquals(1, storedFiles())
        assertEquals(listOf("p1", "p1"), auditActors("ICON_CHANGED"))
    }

    private suspend fun ApplicationTestBuilder.setPreset(
        iconName: String, userId: String = "p1", choreId: String = "c1", familyId: String = "f1"
    ) = client.patch("/family/$familyId/chores/$choreId/icon") {
        bearerAuth(fixture.session(userId))
        contentType(ContentType.Application.Json)
        setBody(Json.encodeToString(UpdateChoreIconRequest(iconName)))
    }

    @Test
    fun `a preset replaces the picture of the chore and of the instances that showed it`() = dataApp {
        insertChore { copy(iconName = "bundled:clean", recurrence = Recurrence.DAILY) }
        insertChore("same") { copy(iconName = "bundled:clean", parentChoreId = "c1") }
        insertChore("own") { copy(iconName = "bundled:dishes", parentChoreId = "c1") }

        assertEquals(HttpStatusCode.OK, setPreset("bundled:laundry").status)
        assertEquals(HttpStatusCode.OK, setPreset("bundled:laundry").status) // a retry changes nothing

        assertEquals("bundled:laundry", chore().iconName)
        assertEquals("bundled:laundry", chore("same").iconName)
        assertEquals("bundled:dishes", chore("own").iconName)
        assertEquals(listOf("p1", "p1"), auditActors("ICON_CHANGED"))
    }

    @Test
    fun `removing an uploaded picture deletes its file`() = dataApp {
        insertChore()
        upload("image", "p1")
        assertEquals(1, storedFiles())

        assertEquals(HttpStatusCode.OK, setPreset("bundled:").status)

        assertEquals("bundled:", chore().iconName)
        assertEquals(0, storedFiles())
        assertEquals(HttpStatusCode.NotFound, getImage().status)
    }

    @Test
    fun `only a parent of the family sets a preset and only a preset is taken`() = dataApp {
        insertChore { copy(iconName = "bundled:clean") }

        assertEquals(HttpStatusCode.Forbidden, setPreset("bundled:laundry", userId = "u1").status)
        assertEquals(HttpStatusCode.Forbidden, setPreset("bundled:laundry", userId = "p2").status)
        assertEquals(HttpStatusCode.NotFound, setPreset("bundled:laundry", userId = "p2", familyId = "f2").status)
        assertEquals(HttpStatusCode.NotFound, setPreset("bundled:laundry", choreId = "gone").status)
        for (invalid in listOf("", "photo.jpg", "/data/photo.jpg", "bundled:" + "x".repeat(5000))) {
            val refused = setPreset(invalid)
            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertTrue(refused.bodyAsText().contains("iconName"))
        }

        assertEquals("bundled:clean", chore().iconName)
        assertEquals(emptyList(), auditActors("ICON_CHANGED"))
    }

    @Test
    fun `a refused image upload leaves no file and keeps the icon`() = dataApp {
        insertChore { copy(iconName = "bundled:clean") }

        assertEquals(HttpStatusCode.BadRequest, upload("image", "p1", PHOTO to "text/plain").status)
        assertEquals(HttpStatusCode.BadRequest, upload("image", "p1", PHOTO to "image/jpeg", PHOTO to "image/jpeg").status)
        assertEquals(HttpStatusCode.BadRequest, upload("image", "p1", *emptyArray()).status)
        assertEquals(HttpStatusCode.PayloadTooLarge, upload("image", "p1", TOO_LARGE to "image/jpeg").status)

        assertEquals("bundled:clean", chore().iconName)
        assertEquals(0, storedFiles())
        assertEquals(emptyList(), auditActors("ICON_CHANGED"))
    }

    // Proof

    @Test
    fun `an uploaded proof submits the chore`() = dataApp {
        insertChore { copy(requiresPhotoProof = true) }

        assertEquals(HttpStatusCode.Created, upload("proof", "u1").status)

        assertEquals(ChoreStatus.PENDING_APPROVAL, chore().status)
        assertEquals(listOf("u1"), auditActors("PROOF_SUBMITTED"))
        // Already submitted: a second upload is refused and its file is not kept.
        assertEquals(HttpStatusCode.Conflict, upload("proof", "u1").status)
        assertEquals(1, storedFiles())
    }

    @Test
    fun `a refused proof upload leaves no file and does not submit`() = dataApp {
        insertChore { copy(requiresPhotoProof = true) }
        insertChore("plain")

        assertEquals(HttpStatusCode.BadRequest, upload("proof", "u1", choreId = "plain").status)
        assertEquals(HttpStatusCode.BadRequest, upload("proof", "u1", PHOTO to "text/plain").status)
        assertEquals(HttpStatusCode.BadRequest, upload("proof", "u1", PHOTO to "image/jpeg", PHOTO to "image/jpeg").status)
        assertEquals(HttpStatusCode.BadRequest, upload("proof", "u1", *emptyArray()).status)
        assertEquals(HttpStatusCode.PayloadTooLarge, upload("proof", "u1", TOO_LARGE to "image/jpeg").status)

        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(0, storedFiles())
    }

    /** Over a real socket: `testApplication` has no network buffers that fill up when the server stops reading. */
    @Test
    fun `an upload far over the limit still gets its answer`() {
        insertChore { copy(requiresPhotoProof = true) }
        val server = embeddedServer(Netty, port = 0, host = "127.0.0.1") { dataRoutes() }.start()
        try {
            val port = runBlocking { server.engine.resolvedConnectors().first().port }
            val body = "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"p.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"
                .toByteArray() + FAR_TOO_LARGE + "\r\n--b--\r\n".toByteArray()

            listOf("proof" to "u1", "image" to "p1").forEach { (kind, userId) ->
                val request = java.net.http.HttpRequest.newBuilder(URI("http://127.0.0.1:$port/family/f1/chores/c1/$kind"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer ${fixture.session(userId)}")
                    .header("Content-Type", "multipart/form-data; boundary=b")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body))
                    .build()
                val answer = java.net.http.HttpClient.newHttpClient()
                    .send(request, java.net.http.HttpResponse.BodyHandlers.ofString())

                assertEquals(HttpStatusCode.PayloadTooLarge.value, answer.statusCode(), kind)
            }
        } finally {
            server.stop(0, 0)
        }
        assertEquals(ChoreStatus.PENDING, chore().status)
        assertEquals(0, storedFiles())
    }

    // Transactions

    @Test
    fun `a transaction is recorded once per id and listed per user`() = dataApp {
        suspend fun post(id: String, userId: String, familyId: String = "f1", parent: String = "p1") =
            client.post("/$familyId/transactions") {
                bearerAuth(fixture.session(parent))
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(Transaction(id, familyId, userId, parent, 10, TransactionType.BONUS, 1L)))
            }.status

        assertEquals(HttpStatusCode.Created, post("t1", "u1"))
        assertEquals(HttpStatusCode.OK, post("t1", "u1"))
        assertEquals(HttpStatusCode.Created, post("t2", "u2"))
        assertEquals(HttpStatusCode.Conflict, post("t1", "v1", familyId = "f2", parent = "p2"))

        val listed = client.get("/f1/transactions?userId=u1") { bearerAuth(fixture.session("p1")) }.bodyAsText()
        assertEquals(listOf("t1"), Json.decodeFromString<List<Transaction>>(listed).map { it.id })
        val otherFamily = client.get("/f2/transactions?userId=u1") { bearerAuth(fixture.session("p2")) }.bodyAsText()
        assertEquals(emptyList(), Json.decodeFromString<List<Transaction>>(otherFamily))
    }

    private companion object {
        val PHOTO = byteArrayOf(1, 2, 3)
        val TOO_LARGE = ByteArray((MAX_IMAGE_BYTES + 1).toInt())

        /** More than the network buffers hold. */
        val FAR_TOO_LARGE = ByteArray((MAX_IMAGE_BYTES * 4).toInt())
    }
}
