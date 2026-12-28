package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import co.touchlab.kermit.Logger
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.HttpClientFactory
import org.aals.family.chore.core.data.remote.PairingDataSource
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingResponse
import org.aals.family.chore.core.data.remote.dto.CreateFamilyResponse
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.SlowPinHash
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.toSha256
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Multi-device sign-in from saved data while the server is down, and the session once it is back. */
class ViewOnlySignInTest {

    private val tokenStorage = FakeTokenStorage()
    private val userDao = FakeUserDao()
    private val reachability = FakeReachability()
    private val paths = mutableListOf<String>()
    private lateinit var server: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData
    private lateinit var repository: AuthRepositoryImpl

    private val mum = User("mum", "family1", "Mum", UserRole.PARENT)
    private val kid = User("kid", "family1", "Kid", UserRole.CHILD, requiresPin = false)

    @BeforeTest
    fun setUp() {
        repository = newRepository()
    }

    /** A new one stands for a restarted app: storage stays, memory is gone. */
    private fun newRepository(): AuthRepositoryImpl {
        val engine = MockEngine { request ->
            paths += request.url.encodedPath
            server(request)
        }
        val baseUrl = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" }
        val logger = Logger.withTag("Test")
        val time = object : TimeProvider { override fun now() = 100L }
        return AuthRepositoryImpl(
            PairingDataSource(HttpClientFactory.create(engine, baseUrl, tokenStorage, logger)),
            tokenStorage,
            userDao,
            FakeFamilyDao(),
            FakeBehaviorDao(),
            SavedSignIns(userDao, FakePinAttemptStore(), tokenStorage, time, logger),
            reachability,
            time,
            logger,
        )
    }

    private fun MockRequestHandleScope.json(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun serverAnswers(user: User, token: String = "session_${user.id}") {
        server = { json(Json.encodeToString(SessionResponse(user, token))) }
    }

    private fun serverRefuses(status: HttpStatusCode) {
        server = { respond("", status) }
    }

    private fun serverDown(noticed: Boolean = true) {
        reachability.reachable.value = !noticed
        reachability.healthy = false
        server = { throw IOException("Connection refused") }
    }

    private fun serverBack() {
        reachability.healthy = true
        reachability.reachable.value = true
    }

    private suspend fun signInOnceThenServerDown(user: User, pin: String?) {
        tokenStorage.saveFamilyId("family1")
        tokenStorage.saveDeviceToken("device")
        serverAnswers(user)
        if (pin == null) repository.selectUser(user.id) else repository.verifyPin(user.id, pin)
        signOutInRealTime()
        serverDown()
        paths.clear()
    }

    /** The virtual clock could end the sign-out timeout before the mock server answers, leaving a late request. */
    private suspend fun signOutInRealTime() = withContext(Dispatchers.Default) { repository.signOut() }

    @Test
    fun `the right PIN opens saved data without any request`() = runTest {
        signInOnceThenServerDown(mum, "1234")

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))

        assertThat(tokenStorage.getUserId()).isEqualTo("mum")
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.isViewOnly.first()).isTrue()
        assertThat(repository.getUser("mum")).isEqualTo(Result.Success(mum))
        assertThat(repository.getCurrentUser()).isEqualTo(Result.Success(mum))
        // Another server could have the address: it must not get the PIN hash.
        assertThat(paths).isEqualTo(emptyList())
    }

    @Test
    fun `a wrong PIN signs no one in`() = runTest {
        signInOnceThenServerDown(mum, "1234")

        assertThat(repository.verifyPin("mum", "4321")).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))

        assertThat(tokenStorage.getUserId()).isNull()
    }

    @Test
    fun `an outage nobody noticed yet - or another server at the address - gets no PIN hash`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        serverDown(noticed = false)

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))

        assertThat(paths).isEqualTo(emptyList())
        assertThat(tokenStorage.isViewOnly.first()).isTrue()
    }

    @Test
    fun `a server lost right after the health check falls back to saved data`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        serverBack()

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))

        assertThat(paths).isEqualTo(listOf("/auth/pin/verify"))
        assertThat(tokenStorage.isViewOnly.first()).isTrue()
    }

    @Test
    fun `a new PIN is not sent while the paired server does not answer`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        serverDown(noticed = false)
        val unreachable = Result.Error(DataError.Network.SERVICE_UNAVAILABLE)

        assertThat(repository.setupPin("mum", "5678")).isEqualTo(unreachable)
        assertThat(repository.addFamilyMember("family1", "Ali", UserRole.CHILD, "5678", true)).isEqualTo(unreachable)

        assertThat(paths).isEqualTo(emptyList())
        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `a PIN changed on another device opens as soon as the server is back`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        // Back, but the last health check does not know it yet.
        reachability.healthy = true
        serverAnswers(mum, "session_new")

        assertThat(repository.verifyPin("mum", "5678")).isEqualTo(Result.Success(Unit))

        assertThat(tokenStorage.getToken()).isEqualTo("session_new")
        serverDown()
        assertThat(repository.verifyPin("mum", "5678")).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `a server that is back ends a lock of this device`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repeat(SavedSignIns.MAX_FAILURES) { repository.verifyPin("mum", "9999") }
        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Error(DataError.Network.TOO_MANY_REQUESTS))
        reachability.healthy = true
        serverAnswers(mum)

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.getToken()).isEqualTo("session_mum")
    }

    @Test
    fun `leaving the PIN screen while the sign-in is saved signs no one in and ends the session`() = runTest {
        tokenStorage.saveFamilyId("family1")
        tokenStorage.saveDeviceToken("device")
        val saving = CompletableDeferred<Unit>()
        userDao.beforePinUpdate = {
            saving.complete(Unit)
            awaitCancellation()
        }
        var endedSession: String? = null
        server = { request ->
            if (request.url.encodedPath == "/auth/logout") {
                endedSession = request.headers[HttpHeaders.Authorization]
                respond("", HttpStatusCode.OK)
            } else {
                json(Json.encodeToString(SessionResponse(mum, "session_late")))
            }
        }

        // Real time, see [signOutInRealTime].
        val signIn = launch(Dispatchers.Default) { repository.verifyPin("mum", "1234") }
        saving.await()
        signIn.cancelAndJoin()

        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(endedSession).isEqualTo("Bearer session_late")
    }

    @Test
    fun `an answer of the server is never overruled by saved data`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        serverBack()
        serverRefuses(HttpStatusCode.Unauthorized)

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))
        assertThat(tokenStorage.getUserId()).isNull()
    }

    @Test
    fun `a child without a PIN enters like the last time`() = runTest {
        signInOnceThenServerDown(kid, pin = null)

        assertThat(repository.selectUser("kid")).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.isViewOnly.first()).isTrue()
    }

    @Test
    fun `someone who never signed in here needs the server`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        userDao.users["kid"] = kid.toEntity()

        assertThat(repository.selectUser("kid")).isEqualTo(Result.Error(DataError.Network.SIGN_IN_NEEDS_SERVER))
        assertThat(paths).isEqualTo(emptyList())
    }

    @Test
    fun `a server that just came back is asked when nothing is saved`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        reachability.healthy = true
        serverAnswers(kid)

        assertThat(repository.selectUser("kid")).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.getToken()).isEqualTo("session_kid")
    }

    @Test
    fun `the founder of a family can sign in while the server is down`() = runTest {
        server = { json(Json.encodeToString(CreateFamilyResponse("family1", mum, "device", "session"))) }
        repository.createFamily("Smiths", "Mum", "1234")
        signOutInRealTime()
        serverDown()

        assertThat(SlowPinHash.isSlowHash(userDao.users["mum"]?.pin)).isTrue()
        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `reloading the members keeps a saved sign-in and a PIN set here replaces it`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        serverBack()
        server = { json("""{"familyName":"Smiths","users":[${Json.encodeToString(mum)}]}""") }
        repository.getFamilyMembers("family1")
        assertThat(SlowPinHash.isSlowHash(userDao.users["mum"]?.pin)).isTrue()

        server = { respond("", HttpStatusCode.OK) }
        repository.setupPin("mum", "5678")
        serverDown()

        assertThat(repository.verifyPin("mum", "1234")).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))
        assertThat(repository.verifyPin("mum", "5678")).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `leaving the family removes tokens and saved sign-ins`() = runTest {
        signInOnceThenServerDown(mum, "1234")

        repository.leaveFamily()

        assertThat(userDao.users["mum"]?.pin).isNull()
        assertThat(tokenStorage.getDeviceToken()).isNull()
        assertThat(tokenStorage.getFamilyId()).isNull()
    }

    @Test
    fun `leaving or changing the family keeps the PIN of a single-device family`() = runTest {
        tokenStorage.setOfflineMode(true)
        repository.createFamily("Smiths", "Mum", "1234")
        val userId = tokenStorage.getUserId()!!
        val familyId = tokenStorage.getFamilyId()!!
        tokenStorage.setOfflineMode(null)

        repository.leaveFamily()
        tokenStorage.saveFamilyId(familyId)
        server = { json(Json.encodeToString(ConfirmPairingResponse("family2", mum.copy(familyId = "family2"), "device"))) }
        repository.confirmPairing("code", "mum")

        tokenStorage.setOfflineMode(true)
        assertThat(repository.verifyPin(userId, "1234")).isEqualTo(Result.Success(Unit))
    }

    @Test
    fun `the session is renewed with the PIN of the view-only sign-in`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()
        var sent = ""
        server = { request ->
            sent = (request.body as io.ktor.http.content.TextContent).text
            json(Json.encodeToString(SessionResponse(mum, "session_new")))
        }

        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.Renewed)

        assertThat(sent.contains("1234".toSha256())).isTrue()
        assertThat(tokenStorage.getToken()).isEqualTo("session_new")
        assertThat(tokenStorage.isViewOnly.first()).isFalse()
        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.NotNeeded)
    }

    @Test
    fun `a child without a PIN gets a session again`() = runTest {
        signInOnceThenServerDown(kid, pin = null)
        repository.selectUser("kid")
        serverBack()
        serverAnswers(kid, "session_new")

        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.Renewed)
        assertThat(paths).isEqualTo(listOf("/auth/session"))
    }

    @Test
    fun `a refused PIN is forgotten and never sent again`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()
        serverRefuses(HttpStatusCode.Unauthorized)

        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.SignInNeeded)
        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.SignInNeeded)

        assertThat(paths).isEqualTo(listOf("/auth/pin/verify"))
        assertThat(userDao.users["mum"]?.pin).isNull()
    }

    @Test
    fun `a locked or lost server keeps the sign-in for later`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.Postponed(DataError.Network.SERVICE_UNAVAILABLE))
        serverBack()
        serverRefuses(HttpStatusCode.TooManyRequests)
        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.Postponed(DataError.Network.TOO_MANY_REQUESTS))

        serverAnswers(mum)
        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.Renewed)
    }

    @Test
    fun `after a restart the user has to sign in again`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()

        assertThat(newRepository().renewSession()).isEqualTo(SessionRenewal.SignInNeeded)
        assertThat(paths).isEqualTo(emptyList())
    }

    @Test
    fun `after a restart nobody has to sign in again while the server is still down`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        // A new process takes the server for reachable until the first health check.
        serverDown(noticed = false)

        assertThat(newRepository().renewSession())
            .isEqualTo(SessionRenewal.Postponed(DataError.Network.SERVICE_UNAVAILABLE))
        assertThat(tokenStorage.isViewOnly.first()).isTrue()
    }

    /** Asks for the session, cancels the caller while the server works on it, runs [meanwhile], then lets it answer. */
    private suspend fun cancelRenewal(meanwhile: suspend () -> Unit): List<String?> = coroutineScope {
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        val endedSessions = mutableListOf<String?>()
        server = { request ->
            if (request.url.encodedPath == "/auth/logout") {
                endedSessions += request.headers[HttpHeaders.Authorization]
                respond("", HttpStatusCode.OK)
            } else {
                asked.complete(Unit)
                answer.await()
                json(Json.encodeToString(SessionResponse(mum, "session_late")))
            }
        }
        // Real time, see [signOutInRealTime].
        val renewal = launch(Dispatchers.Default) { repository.renewSession() }
        asked.await()
        renewal.cancel()
        meanwhile()
        answer.complete(Unit)
        renewal.join()
        endedSessions
    }

    @Test
    fun `leaving the PIN screen while the server checks the PIN ends the session it starts`() = runTest {
        tokenStorage.saveFamilyId("family1")
        tokenStorage.saveDeviceToken("device")
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        var endedSession: String? = null
        server = { request ->
            if (request.url.encodedPath == "/auth/logout") {
                endedSession = request.headers[HttpHeaders.Authorization]
                respond("", HttpStatusCode.OK)
            } else {
                asked.complete(Unit)
                answer.await()
                json(Json.encodeToString(SessionResponse(mum, "session_late")))
            }
        }

        // Real time, see [signOutInRealTime].
        val signIn = launch(Dispatchers.Default) { repository.verifyPin("mum", "1234") }
        asked.await()
        signIn.cancel()
        answer.complete(Unit)
        signIn.join()

        assertThat(endedSession).isEqualTo("Bearer session_late")
        assertThat(tokenStorage.getToken()).isNull()
    }

    @Test
    fun `a cancelled sign-in does not sign out who signed in meanwhile`() = runTest {
        tokenStorage.saveFamilyId("family1")
        tokenStorage.saveDeviceToken("device")
        val hashing = CompletableDeferred<Unit>()
        val hashed = CompletableDeferred<Unit>()
        userDao.beforePinUpdate = {
            userDao.beforePinUpdate = {}
            hashing.complete(Unit)
            // Like the hash itself, which cannot be interrupted.
            withContext(NonCancellable) { hashed.await() }
        }
        val endedSessions = mutableListOf<String?>()
        server = { request ->
            when (request.url.encodedPath) {
                "/auth/logout" -> respond("", HttpStatusCode.OK).also { endedSessions += request.headers[HttpHeaders.Authorization] }
                "/auth/session" -> json(Json.encodeToString(SessionResponse(kid, "session_kid")))
                else -> json(Json.encodeToString(SessionResponse(mum, "session_late")))
            }
        }

        // Real time, see [signOutInRealTime].
        val signIn = launch(Dispatchers.Default) { repository.verifyPin("mum", "1234") }
        hashing.await()
        signIn.cancel()
        withContext(Dispatchers.Default) { repository.selectUser("kid") }
        hashed.complete(Unit)
        signIn.join()

        assertThat(tokenStorage.getToken()).isEqualTo("session_kid")
        assertThat(tokenStorage.getUserId()).isEqualTo("kid")
        assertThat(endedSessions).isEqualTo(listOf("Bearer session_late"))
    }

    @Test
    fun `leaving the PIN screen while a view-only sign-in is saved signs no one in`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        val saving = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        tokenStorage.beforeViewOnlySave = {
            saving.complete(Unit)
            saved.await()
        }

        val signIn = launch(Dispatchers.Default) { repository.verifyPin("mum", "1234") }
        saving.await()
        signIn.cancel()
        saved.complete(Unit)
        signIn.join()

        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(tokenStorage.isViewOnly.first()).isFalse()
    }

    @Test
    fun `a sign-out that cancels the renewal still ends the late session`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()

        val endedSessions = cancelRenewal { signOutInRealTime() }

        assertThat(endedSessions).isEqualTo(listOf("Bearer session_late"))
        assertThat(tokenStorage.getToken()).isNull()
    }

    @Test
    fun `a renewal cancelled by a short outage keeps its session`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()

        val endedSessions = cancelRenewal { }

        assertThat(endedSessions).isEqualTo(emptyList())
        assertThat(tokenStorage.getToken()).isEqualTo("session_late")
        assertThat(tokenStorage.getUserId()).isEqualTo("mum")
    }

    @Test
    fun `an answer after signing out signs no one in and ends the new session`() = runTest {
        signInOnceThenServerDown(mum, "1234")
        repository.verifyPin("mum", "1234")
        serverBack()
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        var endedSession: String? = null
        server = { request ->
            if (request.url.encodedPath == "/auth/logout") {
                endedSession = request.headers[HttpHeaders.Authorization]
                respond("", HttpStatusCode.OK)
            } else {
                asked.complete(Unit)
                answer.await()
                json(Json.encodeToString(SessionResponse(mum, "session_late")))
            }
        }

        // Real time, see [signOutInRealTime]: it ends the late session.
        val renewal = async(Dispatchers.Default) { repository.renewSession() }
        asked.await()
        signOutInRealTime()
        answer.complete(Unit)

        assertThat(renewal.await()).isEqualTo(SessionRenewal.NotNeeded)
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(endedSession).isEqualTo("Bearer session_late")
    }

    @Test
    fun `single-device mode never renews`() = runTest {
        tokenStorage.setOfflineMode(true)
        tokenStorage.saveUserId("mum")

        assertThat(repository.renewSession()).isEqualTo(SessionRenewal.NotNeeded)
    }
}
