package org.aals.family.chore.auth

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.data.local.AuthTokensTable
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.data.repository.SqlAuthTokenRepository
import org.aals.family.chore.data.repository.SqlFamilyRepository
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Bearer tokens become principals, and the family/session/parent guards allow or deny them. */
class AuthenticationTest {

    private val testDir = File("data_test_authentication")
    private val families = SqlFamilyRepository()
    private val tokens = SqlAuthTokenRepository()
    private lateinit var familyId: String
    private lateinit var otherFamilyId: String
    private lateinit var parent: User
    private lateinit var child: User
    private lateinit var otherParent: User

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(FamiliesTable, UsersTable, AuthTokensTable, BehaviorsTable, BehaviorAuditTable) }
        runBlocking {
            familyId = families.createFamily("Smiths").id
            otherFamilyId = families.createFamily("Joneses").id
            parent = families.addUserToFamily(familyId, "Mom", UserRole.PARENT)
            child = families.addUserToFamily(familyId, "Sam", UserRole.CHILD)
            otherParent = families.addUserToFamily(otherFamilyId, "Dad", UserRole.PARENT)
        }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun guardedApp(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            configureAuthentication(tokens, families)
            routing {
                authenticate(AUTH_BEARER) {
                    get("/{familyId}/member") {
                        call.requireFamilyMember(call.parameters["familyId"]!!) ?: return@get
                        call.respond(HttpStatusCode.OK)
                    }
                    get("/{familyId}/session") {
                        val caller = call.requireSession(call.parameters["familyId"]!!) ?: return@get
                        call.respond(HttpStatusCode.OK, caller.userId)
                    }
                    get("/{familyId}/parent") {
                        call.requireParent(call.parameters["familyId"]!!) ?: return@get
                        call.respond(HttpStatusCode.OK)
                    }
                }
                // Outside authenticate: no principal is ever set.
                get("/{familyId}/unguarded") {
                    call.requireFamilyMember(call.parameters["familyId"]!!) ?: return@get
                    call.respond(HttpStatusCode.OK)
                }
            }
        }
        block()
    }

    private suspend fun ApplicationTestBuilder.call(path: String, token: String?): HttpResponse =
        client.get(path) { token?.let { bearerAuth(it) } }

    @Test
    fun `missing or unknown token gets 401`() = guardedApp {
        assertEquals(HttpStatusCode.Unauthorized, call("/$familyId/member", null).status)
        assertEquals(HttpStatusCode.Unauthorized, call("/$familyId/member", "dummy-jwt-${parent.id}").status)
    }

    @Test
    fun `revoked token gets 401`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, parent.id)
        tokens.revoke(token)

        assertEquals(HttpStatusCode.Unauthorized, call("/$familyId/member", token).status)
    }

    @Test
    fun `session whose user is not in the token family gets 401`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, otherParent.id)

        assertEquals(HttpStatusCode.Unauthorized, call("/$familyId/member", token).status)
    }

    @Test
    fun `device credential is a family member but has no session`() = guardedApp {
        val token = tokens.issueDeviceToken(familyId)

        assertEquals(HttpStatusCode.OK, call("/$familyId/member", token).status)
        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/session", token).status)
        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/parent", token).status)
    }

    @Test
    fun `child session passes member and session guards but not parent`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, child.id)

        assertEquals(HttpStatusCode.OK, call("/$familyId/member", token).status)
        assertEquals(HttpStatusCode.OK, call("/$familyId/session", token).status)
        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/parent", token).status)
    }

    @Test
    fun `parent session passes every guard of its own family`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, parent.id)

        assertEquals(HttpStatusCode.OK, call("/$familyId/member", token).status)
        assertEquals(HttpStatusCode.OK, call("/$familyId/session", token).status)
        assertEquals(HttpStatusCode.OK, call("/$familyId/parent", token).status)
    }

    @Test
    fun `token of another family gets 403`() = guardedApp {
        val token = tokens.issueSessionToken(otherFamilyId, otherParent.id)

        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/member", token).status)
        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/parent", token).status)
    }

    @Test
    fun `role is read from the user row on each request`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, child.id)
        assertEquals(HttpStatusCode.Forbidden, call("/$familyId/parent", token).status)

        transaction {
            UsersTable.update({ UsersTable.id eq child.id }) { it[role] = UserRole.PARENT.name }
        }

        assertEquals(HttpStatusCode.OK, call("/$familyId/parent", token).status)
    }

    @Test
    fun `guard outside authenticate answers 401`() = guardedApp {
        val token = tokens.issueSessionToken(familyId, parent.id)

        assertEquals(HttpStatusCode.Unauthorized, call("/$familyId/unguarded", token).status)
    }
}
