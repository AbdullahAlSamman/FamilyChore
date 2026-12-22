package org.aals.family.chore.chore

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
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
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.domain.repository.ChoreRepository
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** T40: a new recurring chore gets its instances at once, and they show the template's picture. */
class RecurringChoreRoutesTest {

    private val testDir = File("data_test_recurring_chore_routes")
    private val fixture = TestFamilies()
    private val chores = SqlChoreRepository()
    private val sessions = ChoreSessionManager()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable) }
        fixture.insert()
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun choreApp(
        upkeepRepository: ChoreRepository = chores,
        block: suspend ApplicationTestBuilder.() -> Unit
    ) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            configureAuthentication(fixture.tokens, fixture.families)
            routing {
                choreRoutes(
                    chores, fixture.families, sessions, LocalDiskFileStorage(File(testDir, "storage")),
                    ChoreScheduler(upkeepRepository, fixture.families, sessions)
                )
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.createChore(recurrence: String, activeDays: String = "[]", penalty: Int = 0): HttpResponse =
        client.post("/family/f1/chores") {
            bearerAuth(fixture.session("p1"))
            contentType(ContentType.Application.Json)
            setBody(
                """{"id":"t1","familyId":"f1","name":"Dishes","description":null,"points":10,""" +
                    """"assignedTo":"u1","createdBy":"p1","recurrence":"$recurrence","activeDays":$activeDays,"penalty":$penalty}"""
            )
        }

    private suspend fun ApplicationTestBuilder.uploadPicture(bytes: ByteArray): HttpResponse =
        client.submitFormWithBinaryData(
            url = "/family/f1/chores/t1/image",
            formData = formData {
                append("file", bytes, Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"dishes.jpg\"")
                })
            },
            block = { bearerAuth(fixture.session("p1")) }
        )

    private suspend fun ApplicationTestBuilder.picture(choreId: String): HttpResponse =
        client.get("/family/f1/chores/$choreId/image") { bearerAuth(fixture.session("u1")) }

    private fun instances() = runBlocking { chores.getChoresByFamily("f1") }.filter { it.parentChoreId == "t1" }

    @Test
    fun `a new daily chore has today's and tomorrow's instances when the create returns`() = choreApp {
        assertEquals(HttpStatusCode.Created, createChore("DAILY").status)

        assertEquals(2, instances().size)
    }

    @Test
    fun `a one-off chore gets no instances`() = choreApp {
        assertEquals(HttpStatusCode.Created, createChore("NONE").status)

        assertEquals(0, instances().size)
    }

    @Test
    fun `a new monthly chore has one instance`() = choreApp {
        assertEquals(HttpStatusCode.Created, createChore("MONTHLY").status)

        assertEquals(1, instances().size)
    }

    @Test
    fun `a weekly chore without a valid day is refused with 400`() = choreApp {
        listOf("[]" to "MISSING", "[9]" to "INVALID_DAY").forEach { (days, code) ->
            val refused = createChore("WEEKLY", days)

            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertContains(refused.bodyAsText(), "activeDays")
            assertContains(refused.bodyAsText(), code)
        }
        assertNull(chores.getChoreById("t1"))
        assertEquals(HttpStatusCode.Created, createChore("WEEKLY", "[1,2,3,4,5,6,7]").status)
    }

    @Test
    fun `the penalty is stored and one out of range is refused with 400`() = choreApp {
        listOf(-1 to "NEGATIVE", 1001 to "TOO_HIGH").forEach { (penalty, code) ->
            val refused = createChore("NONE", penalty = penalty)

            assertEquals(HttpStatusCode.BadRequest, refused.status)
            assertContains(refused.bodyAsText(), "penalty")
            assertContains(refused.bodyAsText(), code)
        }
        assertNull(chores.getChoreById("t1"))

        assertEquals(HttpStatusCode.Created, createChore("NONE", penalty = 7).status)
        assertEquals(7, chores.getChoreById("t1")?.penalty)
    }

    @Test
    fun `a failing upkeep does not fail the create`() {
        val broken = object : ChoreRepository by chores {
            override suspend fun getChoresByFamily(familyId: String): List<Chore> = error("broken row")
        }
        choreApp(upkeepRepository = broken) {
            assertEquals(HttpStatusCode.Created, createChore("DAILY").status)
            assertNotNull(chores.getChoreById("t1"))
        }
    }

    @Test
    fun `instances show the picture uploaded to their template and its replacement`() = choreApp {
        createChore("DAILY")

        assertEquals(HttpStatusCode.OK, uploadPicture(byteArrayOf(1, 2, 3)).status)
        instances().forEach { assertContentEquals(byteArrayOf(1, 2, 3), picture(it.id).bodyAsBytes()) }

        // The first file is deleted by the second upload.
        assertEquals(HttpStatusCode.OK, uploadPicture(byteArrayOf(4, 5)).status)
        instances().forEach { assertContentEquals(byteArrayOf(4, 5), picture(it.id).bodyAsBytes()) }
    }

    @Test
    fun `replacing the template's picture keeps an instance's own icon`() = choreApp {
        createChore("DAILY")
        val own = instances().first().id
        chores.updateChoreIcon(own, "f1", "bundled:clean", "p1")

        uploadPicture(byteArrayOf(1, 2, 3))

        assertEquals("bundled:clean", chores.getChoreById(own)?.iconName)
    }
}
