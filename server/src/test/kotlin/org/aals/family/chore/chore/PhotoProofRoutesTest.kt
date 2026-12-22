package org.aals.family.chore.chore

import io.ktor.client.request.bearerAuth
import io.ktor.server.application.install
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** HTTP-level checks of the proof routes: history is kept and only recorded proofs are downloadable. */
class PhotoProofRoutesTest {

    private val testDir = File("data_test_proof_routes")
    private lateinit var repository: SqlChoreRepository
    private lateinit var storage: LocalDiskFileStorage
    private val fixture = TestFamilies()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable) }
        fixture.insert()
        repository = SqlChoreRepository()
        storage = LocalDiskFileStorage(File(testDir, "storage"))
        runBlocking {
            repository.createChore(
                Chore(
                    id = "c1", familyId = "f1", name = "Dishes", description = null, points = 5,
                    status = ChoreStatus.PENDING, assignedTo = "u1", createdBy = "p1",
                    createdAt = 1L, updatedAt = 1L, requiresPhotoProof = true
                ),
                actorId = "p1"
            )
        }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun ApplicationTestBuilder.setUpRoutes() {
        install(ContentNegotiation) { json() }
        application { configureAuthentication(fixture.tokens, fixture.families) }
        routing { photoProofRoutes(repository, ChoreSessionManager(), storage) }
    }

    private suspend fun ApplicationTestBuilder.upload(name: String): String {
        val response = client.submitFormWithBinaryData(
            url = "/family/f1/chores/c1/proof",
            block = { bearerAuth(fixture.session("u1")) },
            formData = formData {
                append("file", byteArrayOf(1, 2, 3), Headers.build {
                    append(HttpHeaders.ContentType, "image/jpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"$name\"")
                })
            }
        )
        assertEquals(HttpStatusCode.Created, response.status)
        return Json.parseToJsonElement(response.bodyAsText()).jsonObject["fileId"]!!.jsonPrimitive.content
    }

    private suspend fun ApplicationTestBuilder.download(fileId: String) =
        client.get("/family/f1/chores/c1/proof/${fileId.removePrefix("f1/c1/")}") {
            bearerAuth(fixture.session("p1"))
        }.status

    @Test
    fun `declined and new proofs both stay downloadable`() = testApplication {
        setUpRoutes()
        val first = upload("first.jpg")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, actorId = "p1") // parent declines
        val second = upload("second.jpg")

        assertNotEquals(first, second)
        assertEquals(HttpStatusCode.OK, download(first))
        assertEquals(HttpStatusCode.OK, download(second))
    }

    @Test
    fun `files in the chore folder that are not proofs are refused`() = testApplication {
        setUpRoutes()
        upload("proof.jpg")
        val icon = storage.saveFile("f1", "c1", "icon.png", byteArrayOf(9).inputStream())

        assertEquals(HttpStatusCode.NotFound, download(icon))
    }
}
