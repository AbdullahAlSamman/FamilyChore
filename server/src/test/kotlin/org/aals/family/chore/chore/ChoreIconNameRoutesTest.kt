package org.aals.family.chore.chore

import io.ktor.client.request.bearerAuth
import io.ktor.server.application.install
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.validation.ChoreValidator
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T43: `icon_name` takes long device paths and uploaded file names (no varchar(100) 500), capped by `ChoreValidator.ICON_NAME_MAX_LENGTH`. */
class ChoreIconNameRoutesTest {

    private val testDir = File("data_test_icon_name")
    private lateinit var repository: SqlChoreRepository
    private val fixture = TestFamilies()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable) }
        fixture.insert()
        repository = SqlChoreRepository()
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun ApplicationTestBuilder.setUpRoutes() {
        install(ContentNegotiation) { json() }
        application { configureAuthentication(fixture.tokens, fixture.families) }
        val sessions = ChoreSessionManager()
        routing {
            choreRoutes(
                repository, fixture.families, sessions, LocalDiskFileStorage(File(testDir, "storage")),
                ChoreScheduler(repository, fixture.families, sessions)
            )
        }
    }

    private suspend fun ApplicationTestBuilder.createChore(id: String, iconName: String, name: String = "Dishes") =
        client.post("/family/f1/chores") {
            bearerAuth(fixture.session("p1"))
            contentType(ContentType.Application.Json)
            setBody(
                """{"id":"$id","familyId":"f1","name":"$name","description":null,"points":10,""" +
                    """"assignedTo":"u1","createdBy":"p1","iconName":"$iconName"}"""
            )
        }

    @Test
    fun `chore created with a long local image path keeps the full path`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()
        val devicePath = "/Users/some-long-user-name/.familychore/cache/" + "nested/".repeat(20) + "temp_chore_image.jpg"
        assertTrue(devicePath.length > 100)

        assertEquals(HttpStatusCode.Created, createChore(id, devicePath).status)
        assertEquals(devicePath, runBlocking { repository.getChoreById(id) }?.iconName)
    }

    @Test
    fun `icon name of exactly the cap is accepted and one character more is refused with 400`() = testApplication {
        setUpRoutes()
        val max = ChoreValidator.ICON_NAME_MAX_LENGTH
        val atCap = UUID.randomUUID().toString()
        val overCap = UUID.randomUUID().toString()

        assertEquals(HttpStatusCode.Created, createChore(atCap, "x".repeat(max)).status)
        val refused = createChore(overCap, "x".repeat(max + 1))

        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertTrue(refused.bodyAsText().contains("iconName"))
        assertNull(runBlocking { repository.getChoreById(overCap) })
    }

    @Test
    fun `a chore named like a default behavior is refused with 400`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()

        val refused = createChore(id, "bundled:broom", name = "Helping others")

        assertEquals(HttpStatusCode.BadRequest, refused.status)
        assertTrue(refused.bodyAsText().contains("IS_BEHAVIOR"))
        assertNull(runBlocking { repository.getChoreById(id) })
    }

    @Test
    fun `uploading an image with a long file name stores it as the icon`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()
        createChore(id, "bundled:broom")
        val longName = "a".repeat(120) + ".jpg"

        val response = client.submitFormWithBinaryData(
            url = "/family/f1/chores/$id/image",
            block = { bearerAuth(fixture.session("p1")) },
            formData = formData {
                append("file", byteArrayOf(1, 2, 3), Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"$longName\"")
                })
            }
        )

        assertEquals(HttpStatusCode.OK, response.status)
        val iconName = runBlocking { repository.getChoreById(id) }?.iconName.orEmpty()
        assertTrue(iconName.endsWith("_$longName"), "icon was $iconName")
        assertTrue(iconName.length > 100)
    }
}
