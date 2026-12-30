package org.aals.family.chore.auth

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.remote.dto.AddUserRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingResponse
import org.aals.family.chore.core.data.remote.dto.CreateFamilyRequest
import org.aals.family.chore.core.data.remote.dto.CreateFamilyResponse
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenRequest
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenResponse
import org.aals.family.chore.core.data.remote.dto.InviteStatusRequest
import org.aals.family.chore.core.data.remote.dto.InviteStatusResponse
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.data.remote.dto.PairingUsersRequest
import org.aals.family.chore.core.data.remote.dto.PairingUsersResponse
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.data.remote.dto.SetupPinRequest
import org.aals.family.chore.core.data.remote.dto.StartSessionRequest
import org.aals.family.chore.core.data.remote.dto.UpdateUserSettingsRequest
import org.aals.family.chore.core.data.remote.dto.VerifyPinRequest
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.toSha256
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.data.local.AuthTokensTable
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.PinsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.data.repository.SqlAuthTokenRepository
import org.aals.family.chore.data.repository.SqlFamilyRepository
import org.aals.family.chore.domain.repository.StoredToken
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T40: who may call each `/auth` route, which tokens they get, and the PIN lockout. */
class AuthRoutesTest {

    private val testDir = File("data_test_auth_routes")
    private val families = SqlFamilyRepository()
    private val tokens = SqlAuthTokenRepository()
    private val pairing = PairingManager()
    private var now = 0L
    private val limiter = PinAttemptLimiter(clock = { now })

    private lateinit var familyId: String
    private lateinit var parent: User
    private lateinit var child: User
    private lateinit var otherFamilyId: String
    private lateinit var otherParent: User

    private val pin = "1234".toSha256()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(FamiliesTable, UsersTable, PinsTable, AuthTokensTable, BehaviorsTable, BehaviorAuditTable) }
        runBlocking {
            familyId = families.createFamily("Smiths").id
            parent = families.addUserToFamily(familyId, "Mom", UserRole.PARENT)
            families.setPin(parent.id, pin)
            child = families.addUserToFamily(familyId, "Sam", UserRole.CHILD, requiresPin = false)
            otherFamilyId = families.createFamily("Joneses").id
            otherParent = families.addUserToFamily(otherFamilyId, "Dad", UserRole.PARENT)
        }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun authApp(block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            install(ContentNegotiation) { json() }
            configureAuthentication(tokens, families)
            routing { pairingRoutes(families, pairing, tokens, limiter, ChoreSessionManager()) }
        }
        block()
    }

    private fun device(family: String = familyId) = runBlocking { tokens.issueDeviceToken(family) }
    private fun session(user: User) = runBlocking { tokens.issueSessionToken(user.familyId, user.id) }

    private suspend inline fun <reified T> ApplicationTestBuilder.postJson(path: String, body: T, token: String?): HttpResponse =
        client.post(path) {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(body))
        }

    private suspend fun ApplicationTestBuilder.getWith(path: String, token: String?): HttpResponse =
        client.get(path) { token?.let { bearerAuth(it) } }

    private suspend inline fun <reified T> HttpResponse.decode(): T = Json.decodeFromString(bodyAsText())

    // Bootstrap routes

    @Test
    fun `create family needs no token and returns a device credential and a parent session`() = authApp {
        val response = postJson("/auth/family/create", CreateFamilyRequest("Browns", "Ann", pin), token = null)

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.decode<CreateFamilyResponse>()
        assertEquals(StoredToken.Device(body.familyId), tokens.resolve(body.deviceToken))
        assertEquals(StoredToken.Session(body.familyId, body.parentUser.id), tokens.resolve(body.sessionToken))
    }

    @Test
    fun `pair confirm returns only a device credential`() = authApp {
        val code = pairing.generateToken(familyId)

        val response = postJson("/auth/pair/confirm", ConfirmPairingRequest(code, child.id), token = null)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(StoredToken.Device(familyId), tokens.resolve(response.decode<ConfirmPairingResponse>().deviceToken))
    }

    @Test
    fun `the pairing code lists the members only from the request body`() = authApp {
        val code = pairing.generateToken(familyId)

        val response = postJson("/auth/pair/users", PairingUsersRequest(code), token = null)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(setOf(parent.id, child.id), response.decode<PairingUsersResponse>().users.map { it.id }.toSet())
        assertEquals(HttpStatusCode.BadRequest, postJson("/auth/pair/users", PairingUsersRequest("wrong"), token = null).status)
        assertFalse(client.get("/auth/pair/users?token=$code").status == HttpStatusCode.OK)
    }

    // Family and member routes

    @Test
    fun `families list is parent only and shows only the caller's family`() = authApp {
        assertEquals(HttpStatusCode.Unauthorized, getWith("/auth/families", null).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/auth/families", device()).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/auth/families", session(child)).status)

        val response = getWith("/auth/families", session(parent))

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(Family(familyId, "Smiths")), response.decode<List<Family>>())
    }

    @Test
    fun `members list needs a token of that family`() = authApp {
        assertEquals(HttpStatusCode.Unauthorized, getWith("/auth/family/$familyId/users", null).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/auth/family/$familyId/users", device(otherFamilyId)).status)

        val response = getWith("/auth/family/$familyId/users", device())

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(setOf(parent.id, child.id), response.decode<PairingUsersResponse>().users.map { it.id }.toSet())
    }

    @Test
    fun `user profile needs a token of the user's family`() = authApp {
        assertEquals(HttpStatusCode.OK, getWith("/auth/user/${child.id}", device()).status)
        assertEquals(HttpStatusCode.Forbidden, getWith("/auth/user/${child.id}", session(otherParent)).status)
        assertEquals(HttpStatusCode.NotFound, getWith("/auth/user/nobody", device()).status)
    }

    @Test
    fun `only a parent of the family adds members`() = authApp {
        val request = AddUserRequest("Lea", UserRole.CHILD)
        val path = "/auth/family/$familyId/user"

        assertEquals(HttpStatusCode.Unauthorized, postJson(path, request, null).status)
        assertEquals(HttpStatusCode.Forbidden, postJson(path, request, device()).status)
        assertEquals(HttpStatusCode.Forbidden, postJson(path, request, session(child)).status)
        assertEquals(HttpStatusCode.Forbidden, postJson(path, request, session(otherParent)).status)

        assertEquals(HttpStatusCode.OK, postJson(path, request, session(parent)).status)
    }

    @Test
    fun `a parent is added only with a PIN and the PIN is stored`() = authApp {
        val path = "/auth/family/$familyId/user"

        val withoutPin = postJson(path, AddUserRequest("Bob", UserRole.PARENT), session(parent))
        assertEquals(HttpStatusCode.BadRequest, withoutPin.status)
        assertTrue(withoutPin.bodyAsText().contains("\"pin\""))

        val added = postJson(path, AddUserRequest("Bob", UserRole.PARENT, pin = pin), session(parent)).decode<User>()
        assertTrue(families.verifyPin(added.id, pin))
    }

    @Test
    fun `only a parent of the user's family changes PIN settings`() = authApp {
        val path = "/auth/user/${child.id}/settings"
        suspend fun patch(token: String) = client.patch(path) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(Json.encodeToString(UpdateUserSettingsRequest(true)))
        }

        assertEquals(HttpStatusCode.Forbidden, patch(session(child)).status)
        assertEquals(HttpStatusCode.Forbidden, patch(session(otherParent)).status)
        assertEquals(HttpStatusCode.OK, patch(session(parent)).status)
        assertTrue(families.getUser(child.id)!!.requiresPin)
    }

    @Test
    fun `only a parent of the family generates pairing codes`() = authApp {
        val request = GeneratePairingTokenRequest(familyId)

        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pair/generate", request, session(child)).status)
        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pair/generate", request, session(otherParent)).status)

        val response = postJson("/auth/pair/generate", request, session(parent))
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(familyId, pairing.validateToken(response.decode<GeneratePairingTokenResponse>().pairingToken))
    }

    @Test
    fun `only a parent of the family learns that a pairing code was used`() = authApp {
        val code = pairing.generateToken(familyId)
        val request = InviteStatusRequest(familyId, code)
        suspend fun status() = postJson("/auth/pair/status", request, session(parent)).decode<InviteStatusResponse>().status

        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pair/status", request, session(child)).status)
        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pair/status", request, session(otherParent)).status)
        assertEquals(InviteStatus.ACTIVE, status())

        assertEquals(HttpStatusCode.OK, postJson("/auth/pair/confirm", ConfirmPairingRequest(code, child.id), token = null).status)
        assertEquals(InviteStatus.USED, status())
        assertEquals(HttpStatusCode.BadRequest, postJson("/auth/pair/confirm", ConfirmPairingRequest(code, child.id), token = null).status)
    }

    // Sessions

    @Test
    fun `a child without a PIN gets a session from a paired device`() = authApp {
        val response = postJson("/auth/session", StartSessionRequest(child.id), device())

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(StoredToken.Session(familyId, child.id), tokens.resolve(response.decode<SessionResponse>().sessionToken))
    }

    @Test
    fun `no PIN-less session for a parent, a child who needs a PIN or another family`() = authApp {
        val pinChild = families.addUserToFamily(familyId, "Max", UserRole.CHILD, requiresPin = true)
        val noPinParent = families.addUserToFamily(familyId, "Pat", UserRole.PARENT, requiresPin = false)

        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/session", StartSessionRequest(pinChild.id), device()).status)
        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/session", StartSessionRequest(noPinParent.id), device()).status)
        assertEquals(
            HttpStatusCode.Forbidden,
            postJson("/auth/session", StartSessionRequest(child.id), device(otherFamilyId)).status
        )
    }

    @Test
    fun `logout revokes the session and keeps the device credential`() = authApp {
        val deviceToken = device()
        val sessionToken = session(parent)

        assertEquals(HttpStatusCode.OK, client.post("/auth/logout") { bearerAuth(sessionToken) }.status)
        assertEquals(HttpStatusCode.OK, client.post("/auth/logout") { bearerAuth(deviceToken) }.status)

        assertNull(tokens.resolve(sessionToken))
        assertEquals(StoredToken.Device(familyId), tokens.resolve(deviceToken))
    }

    // PIN setup

    @Test
    fun `a device or a sibling cannot set a child's first PIN but a parent can`() = authApp {
        val pinChild = families.addUserToFamily(familyId, "Max", UserRole.CHILD, requiresPin = true)
        val request = SetupPinRequest(pinChild.id, pin)

        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pin/setup", request, device()).status)
        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pin/setup", request, session(child)).status)
        assertFalse(families.hasPin(pinChild.id))

        assertEquals(HttpStatusCode.OK, postJson("/auth/pin/setup", request, session(parent)).status)
        assertTrue(families.verifyPin(pinChild.id, pin))
    }

    @Test
    fun `a child without a PIN sets their own first PIN`() = authApp {
        assertEquals(HttpStatusCode.OK, postJson("/auth/pin/setup", SetupPinRequest(child.id, pin), session(child)).status)
        assertTrue(families.verifyPin(child.id, pin))
    }

    @Test
    fun `a device or a child cannot set a parent's PIN`() = authApp {
        val noPinParent = families.addUserToFamily(familyId, "Pat", UserRole.PARENT)
        val request = SetupPinRequest(noPinParent.id, pin)

        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pin/setup", request, device()).status)
        assertEquals(HttpStatusCode.Forbidden, postJson("/auth/pin/setup", request, session(child)).status)
        assertFalse(families.hasPin(noPinParent.id))
    }

    @Test
    fun `users change their own PIN and parents change anyone's in their family`() = authApp {
        families.setPin(child.id, pin)
        val newPin = "5678".toSha256()

        assertEquals(HttpStatusCode.OK, postJson("/auth/pin/setup", SetupPinRequest(child.id, newPin), session(child)).status)
        assertEquals(HttpStatusCode.OK, postJson("/auth/pin/setup", SetupPinRequest(child.id, pin), session(parent)).status)
        assertEquals(
            HttpStatusCode.Forbidden,
            postJson("/auth/pin/setup", SetupPinRequest(child.id, newPin), session(otherParent)).status
        )
        assertTrue(families.verifyPin(child.id, pin))
    }

    @Test
    fun `the founding parent's PIN is stored with the family and works at once`() = authApp {
        val created = postJson("/auth/family/create", CreateFamilyRequest("Browns", "Ann", pin), token = null)
            .decode<CreateFamilyResponse>()

        val signIn = postJson("/auth/pin/verify", VerifyPinRequest(created.parentUser.id, pin), created.deviceToken)

        assertEquals(HttpStatusCode.OK, signIn.status)
        assertEquals(
            StoredToken.Session(created.familyId, created.parentUser.id),
            tokens.resolve(signIn.decode<SessionResponse>().sessionToken)
        )
    }

    @Test
    fun `a family is not created without a valid founder PIN`() = authApp {
        val response = postJson("/auth/family/create", CreateFamilyRequest("Browns", "Ann", "1234"), token = null)

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("\"pin\""))
        assertEquals(listOf("Smiths", "Joneses"), families.getAllFamilies().map { it.name })
    }

    // PIN verify

    @Test
    fun `correct PIN returns a session and a wrong one 401`() = authApp {
        val ok = postJson("/auth/pin/verify", VerifyPinRequest(parent.id, pin), device())
        assertEquals(HttpStatusCode.OK, ok.status)
        assertEquals(StoredToken.Session(familyId, parent.id), tokens.resolve(ok.decode<SessionResponse>().sessionToken))

        val wrong = postJson("/auth/pin/verify", VerifyPinRequest(parent.id, "0000".toSha256()), device())
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
    }

    @Test
    fun `PIN verify needs a token of the user's family`() = authApp {
        assertEquals(HttpStatusCode.Unauthorized, postJson("/auth/pin/verify", VerifyPinRequest(parent.id, pin), null).status)
        assertEquals(
            HttpStatusCode.Forbidden,
            postJson("/auth/pin/verify", VerifyPinRequest(parent.id, pin), device(otherFamilyId)).status
        )
    }

    @Test
    fun `wrong PINs sent in parallel are locked out after five`() = authApp {
        val wrong = VerifyPinRequest(parent.id, "0000".toSha256())
        val deviceToken = device()

        val answers = coroutineScope {
            (1..20).map { async { postJson("/auth/pin/verify", wrong, deviceToken).status } }.awaitAll()
        }

        assertEquals(5, answers.count { it == HttpStatusCode.Unauthorized })
        assertEquals(15, answers.count { it == HttpStatusCode.TooManyRequests })
    }

    @Test
    fun `five wrong PINs lock the user for five minutes even for the right PIN`() = authApp {
        val wrong = VerifyPinRequest(parent.id, "0000".toSha256())
        repeat(5) { assertEquals(HttpStatusCode.Unauthorized, postJson("/auth/pin/verify", wrong, device()).status) }

        val locked = postJson("/auth/pin/verify", VerifyPinRequest(parent.id, pin), device())
        assertEquals(HttpStatusCode.TooManyRequests, locked.status)
        assertEquals("300", locked.headers[HttpHeaders.RetryAfter])

        now += 5 * 60 * 1000L
        assertEquals(HttpStatusCode.OK, postJson("/auth/pin/verify", VerifyPinRequest(parent.id, pin), device()).status)
    }
}
