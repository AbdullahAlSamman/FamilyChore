package org.aals.family.chore.validation

import io.ktor.client.request.bearerAuth
import io.ktor.server.application.install
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.auth.configureAuthentication
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.chore.ChoreScheduler
import org.aals.family.chore.chore.choreRoutes
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.data.repository.SqlBehaviorRepository
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import org.aals.family.chore.transaction.transactionRoutes
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T43: ids longer than the `varchar(50)` columns are refused with 400 instead of a 500 from the insert. */
class IdValidationRoutesTest {

    private val testDir = File("data_test_id_validation")
    private lateinit var choreRepository: SqlChoreRepository
    private lateinit var transactionRepository: SqlTransactionRepository
    private val fixture = TestFamilies()

    private val tooLongId = "chore_${UUID.randomUUID()}_1766000000000" // the old client format, 56 characters

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable, TransactionsTable) }
        fixture.insert()
        choreRepository = SqlChoreRepository()
        transactionRepository = SqlTransactionRepository()
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun ApplicationTestBuilder.setUpRoutes() {
        install(ContentNegotiation) { json() }
        application { configureAuthentication(fixture.tokens, fixture.families) }
        routing {
            val sessions = ChoreSessionManager()
            choreRoutes(
                choreRepository, fixture.families, sessions, LocalDiskFileStorage(File(testDir, "storage")),
                ChoreScheduler(choreRepository, fixture.families, sessions)
            )
            transactionRoutes(transactionRepository, fixture.families, SqlBehaviorRepository(), sessions)
        }
    }

    private suspend fun ApplicationTestBuilder.postChore(idJson: String) = client.post("/family/f1/chores") {
        bearerAuth(fixture.session("p1"))
        contentType(ContentType.Application.Json)
        setBody(
            """{$idJson"familyId":"f1","name":"Dishes","description":null,"points":10,""" +
                """"assignedTo":"u1","createdBy":"p1"}"""
        )
    }

    private suspend fun ApplicationTestBuilder.postTransaction(id: String, familyId: String = "f1") =
        client.post("/$familyId/transactions") {
        // Each family's own parent, paying one of its own children.
        bearerAuth(fixture.session(if (familyId == "f2") "p2" else "p1"))
        contentType(ContentType.Application.Json)
        setBody(
            """{"id":"$id","familyId":"$familyId","userId":"${if (familyId == "f2") "v1" else "u1"}","adminId":"p1","amount":10,""" +
                """"type":"BONUS","timestamp":1}"""
        )
    }

    @Test
    fun `chore with an id over 50 characters is refused with 400 and not stored`() = testApplication {
        setUpRoutes()

        val response = postChore(""""id":"$tooLongId",""")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("TOO_LONG"))
        assertNull(runBlocking { choreRepository.getChoreById(tooLongId) })
    }

    @Test
    fun `chore with a UUID id is created`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()

        val response = postChore(""""id":"$id",""")

        assertEquals(HttpStatusCode.Created, response.status)
        assertNotNull(runBlocking { choreRepository.getChoreById(id) })
    }

    @Test
    fun `chore without a client id still gets a server id`() = testApplication {
        setUpRoutes()

        assertEquals(HttpStatusCode.Created, postChore("").status)
        assertEquals(HttpStatusCode.Created, postChore(""""id":"",""").status)
    }

    @Test
    fun `transaction with an id over 50 characters is refused with 400 and not stored`() = testApplication {
        setUpRoutes()

        val response = postTransaction(tooLongId)

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("TOO_LONG"))
        assertTrue(runBlocking { transactionRepository.getTransactionsForFamily("f1") }.isEmpty())
    }

    @Test
    fun `transaction with a UUID id is recorded`() = testApplication {
        setUpRoutes()

        assertEquals(HttpStatusCode.Created, postTransaction(UUID.randomUUID().toString()).status)
        assertEquals(1, runBlocking { transactionRepository.getTransactionsForFamily("f1") }.size)
    }

    @Test
    fun `a retried transaction is answered 200 and recorded once`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()

        assertEquals(HttpStatusCode.Created, postTransaction(id).status)
        assertEquals(HttpStatusCode.OK, postTransaction(id).status)
        assertEquals(1, runBlocking { transactionRepository.getTransactionsForFamily("f1") }.size)
    }

    @Test
    fun `a transaction id used by another family is refused with 409`() = testApplication {
        setUpRoutes()
        val id = UUID.randomUUID().toString()
        postTransaction(id, familyId = "f2")

        assertEquals(HttpStatusCode.Conflict, postTransaction(id).status)
        assertTrue(runBlocking { transactionRepository.getTransactionsForFamily("f1") }.isEmpty())
    }
}
