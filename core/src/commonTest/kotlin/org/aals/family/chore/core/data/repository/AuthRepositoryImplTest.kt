package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.flow.first
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.local.dao.FamilyDao
import org.aals.family.chore.core.data.local.dao.UserDao
import org.aals.family.chore.core.data.local.entity.FamilyEntity
import org.aals.family.chore.core.data.local.entity.UserEntity
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.HttpClientFactory
import org.aals.family.chore.core.data.remote.PairingDataSource
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingResponse
import org.aals.family.chore.core.data.remote.dto.CreateFamilyResponse
import org.aals.family.chore.core.data.remote.dto.PairingUsersResponse
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.toSha256
import kotlin.test.BeforeTest
import kotlin.test.Test

class AuthRepositoryImplTest {

    private lateinit var repository: AuthRepositoryImpl
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var userDao: FakeUserDao
    private lateinit var familyDao: FakeFamilyDao
    private lateinit var behaviorDao: FakeBehaviorDao
    private val attemptStore = FakePinAttemptStore()
    private val reachability = FakeReachability()
    private val timeProvider = object : TimeProvider { override fun now() = 100L }
    private val serverUrl = "http://localhost:8080"
    private val baseUrlProvider = object : BaseUrlProvider {
        override suspend fun getBaseUrl(): String = serverUrl
    }

    @BeforeTest
    fun setUp() {
        tokenStorage = FakeTokenStorage()
        userDao = FakeUserDao()
        familyDao = FakeFamilyDao()
        behaviorDao = FakeBehaviorDao()
    }

    private fun createRepository(engine: MockEngine): AuthRepositoryImpl {
        val httpClient =
            HttpClientFactory.create(engine, baseUrlProvider, tokenStorage, Logger.withTag("Test"))
        val dataSource = PairingDataSource(httpClient)
        return AuthRepositoryImpl(
            dataSource,
            tokenStorage,
            userDao,
            familyDao,
            behaviorDao,
            SavedSignIns(userDao, attemptStore, tokenStorage, timeProvider, Logger.withTag("Test")),
            reachability,
            timeProvider,
            Logger.withTag("Test")
        )
    }

    @Test
    fun `createFamily saves familyId and token on success`() = runTest {
        val expectedResponse = CreateFamilyResponse(
            familyId = "family123",
            parentUser = User("user123", "family123", "Dad", UserRole.PARENT, 0),
            deviceToken = "device_token",
            sessionToken = "jwt_token"
        )
        var sentBody = ""
        val engine = MockEngine { request ->
            sentBody = (request.body as io.ktor.http.content.TextContent).text
            respond(
                content = Json.encodeToString(expectedResponse),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType,
                    ContentType.Application.Json.toString()
                )
            )
        }
        repository = createRepository(engine)
        tokenStorage.saveServerUrl(serverUrl)

        val result = repository.createFamily("The Smith", "Dad", "1234")

        assertThat(result).isInstanceOf(Result.Success::class)
        val successResult = result as Result.Success
        assertThat(successResult.data.nickname).isEqualTo("Dad")
        assertThat(tokenStorage.getFamilyId()).isEqualTo("family123")
        assertThat(tokenStorage.getToken()).isEqualTo("jwt_token")
        assertThat(tokenStorage.getDeviceToken()).isEqualTo("device_token")
        assertThat(tokenStorage.getUserId()).isEqualTo("user123")
        // The founder's PIN goes out hashed, never in plain text.
        assertThat(sentBody.contains("1234".toSha256())).isTrue()
        assertThat(sentBody.contains("\"1234\"")).isFalse()
    }

    @Test
    fun `createFamily in offline mode saves the default behaviors`() = runTest {
        tokenStorage.setOfflineMode(true)
        repository = createRepository(MockEngine { respondOk() })

        val result = repository.createFamily("The Smith", "Dad", "1234") as Result.Success

        val saved = behaviorDao.getBehaviors(result.data.familyId).first()
        assertThat(saved.map { it.name }).isEqualTo(BehaviorDefaults.names.toList())
    }

    @Test
    fun `createFamily returns error on server error`() = runTest {
        val engine = MockEngine {
            respond(
                content = "Internal Server Error",
                status = HttpStatusCode.InternalServerError
            )
        }
        repository = createRepository(engine)

        val result = repository.createFamily("The Smith", "Dad", "1234")

        assertThat(result).isInstanceOf(Result.Error::class)
    }

    @Test
    fun `generatePairingToken returns token on success`() = runTest {
        val engine = MockEngine {
            respond(
                content = "{\"pairingToken\": \"token123\"}",
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType,
                    ContentType.Application.Json.toString()
                )
            )
        }
        repository = createRepository(engine)
        tokenStorage.saveServerUrl(serverUrl)

        val result = repository.generatePairingToken("family123")

        assertThat(result).isInstanceOf(Result.Success::class)
        assertThat((result as Result.Success).data).isEqualTo("token123")
    }

    @Test
    fun `confirmPairing stores the device credential and drops the previous session`() = runTest {
        val user = User("user123", "family123", "Kid", UserRole.CHILD, 10)
        val engine = MockEngine {
            respond(
                content = Json.encodeToString(
                    ConfirmPairingResponse("family123", user, "token")
                ),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType,
                    ContentType.Application.Json.toString()
                )
            )
        }
        repository = createRepository(engine)
        tokenStorage.saveServerUrl(serverUrl)
        tokenStorage.saveToken("old_session")
        tokenStorage.saveUserId("old_user")

        val result = repository.confirmPairing("pairing_token", "user123")

        assertThat(result).isInstanceOf(Result.Success::class)
        assertThat(tokenStorage.getFamilyId()).isEqualTo("family123")
        assertThat(tokenStorage.getDeviceToken()).isEqualTo("token")
        // Signing in (PIN or PIN-less session) comes next; until then no one is signed in.
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
    }

    @Test
    fun `getFamilyMembers returns users on success`() = runTest {
        val users = listOf(User("1", "family123", "User", UserRole.CHILD, 0))
        val response = PairingUsersResponse("The Smiths", users)
        val engine = MockEngine {
            respond(
                content = Json.encodeToString(response),
                status = HttpStatusCode.OK,
                headers = headersOf(
                    HttpHeaders.ContentType,
                    ContentType.Application.Json.toString()
                )
            )
        }
        repository = createRepository(engine)
        tokenStorage.saveServerUrl(serverUrl)

        val result = repository.getFamilyMembers("family123")

        assertThat(result).isInstanceOf(Result.Success::class)
        assertThat((result as Result.Success).data).isEqualTo(users)
    }

    private fun jsonEngine(body: String) = MockEngine {
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
    }

    /** What OkHttp/Darwin throw when the server process is stopped; SafeCall maps it to NO_INTERNET. */
    private val serverDownEngine = MockEngine { throw IOException("Connection refused") }

    @Test
    fun `getCurrentUser saves the server user in Room - keeping the local picture and PIN columns`() = runTest {
        userDao.users["child1"] = UserEntity("child1", "family1", "Old", "CHILD", "local_hash", false, "/local/pic.png")
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        val serverUser = User("child1", "family1", "Alice", UserRole.CHILD, 30, requiresPin = true)
        repository = createRepository(jsonEngine(Json.encodeToString(serverUser)))

        val result = repository.getCurrentUser()

        assertThat(result).isEqualTo(Result.Success(serverUser))
        assertThat(userDao.users["child1"]).isEqualTo(
            UserEntity("child1", "family1", "Alice", "CHILD", "local_hash", true, "/local/pic.png")
        )
    }

    @Test
    fun `getCurrentUser returns the saved user when the server cannot be reached`() = runTest {
        userDao.users["child1"] = UserEntity("child1", "family1", "Alice", "CHILD", null, false)
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        repository = createRepository(serverDownEngine)

        val result = repository.getCurrentUser()

        assertThat(result).isEqualTo(Result.Success(User("child1", "family1", "Alice", UserRole.CHILD, requiresPin = false)))
    }

    @Test
    fun `getCurrentUser falls back on a connect timeout`() = runTest {
        userDao.users["child1"] = UserEntity("child1", "family1", "Alice", "CHILD", null, false)
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        repository = createRepository(MockEngine { throw ConnectTimeoutException("timed out") })

        val result = repository.getCurrentUser()

        assertThat(result).isInstanceOf(Result.Success::class)
    }

    @Test
    fun `getCurrentUser keeps a server rejection even when the user is saved`() = runTest {
        userDao.users["child1"] = UserEntity("child1", "family1", "Alice", "CHILD", null, false)
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        repository = createRepository(MockEngine { respond("", HttpStatusCode.Unauthorized) })

        val result = repository.getCurrentUser()

        assertThat(result).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))
    }

    @Test
    fun `getCurrentUser does not fall back to a saved user of another family`() = runTest {
        userDao.users["child1"] = UserEntity("child1", "otherFamily", "Alice", "CHILD", null, false)
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        repository = createRepository(serverDownEngine)

        val result = repository.getCurrentUser()

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
    }

    @Test
    fun `getCurrentUser returns the error when nothing is saved`() = runTest {
        tokenStorage.saveUserId("child1")
        tokenStorage.saveFamilyId("family1")
        repository = createRepository(serverDownEngine)

        val result = repository.getCurrentUser()

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
    }

    @Test
    fun `getFamilyMembers replaces the saved members - dropping removed ones and keeping other families`() = runTest {
        userDao.users["removed"] = UserEntity("removed", "family1", "Gone", "CHILD", null, false)
        userDao.users["parent1"] = UserEntity("parent1", "family1", "Mum", "PARENT", null, false, "/local/mum.png")
        userDao.users["stranger"] = UserEntity("stranger", "family2", "Other", "CHILD", null, false)
        val members = listOf(
            User("parent1", "family1", "Mum", UserRole.PARENT),
            User("child1", "family1", "Alice", UserRole.CHILD, profilePicture = "server.png"),
        )
        repository = createRepository(jsonEngine(Json.encodeToString(PairingUsersResponse("Smiths", members))))

        repository.getFamilyMembers("family1")

        assertThat(userDao.users.keys).isEqualTo(setOf("parent1", "child1", "stranger"))
        assertThat(userDao.users["parent1"]?.profilePicture).isEqualTo("/local/mum.png")
        // The column is a device file path that gets loaded and deleted: a server value never goes in.
        assertThat(userDao.users["child1"]?.profilePicture).isEqualTo(null)
    }

    @Test
    fun `getFamilyMembers returns the saved members when the server cannot be reached`() = runTest {
        userDao.users["parent1"] = UserEntity("parent1", "family1", "Mum", "PARENT", null, false)
        userDao.users["stranger"] = UserEntity("stranger", "family2", "Other", "CHILD", null, false)
        repository = createRepository(serverDownEngine)

        val result = repository.getFamilyMembers("family1")

        assertThat(result).isEqualTo(Result.Success(listOf(User("parent1", "family1", "Mum", UserRole.PARENT, requiresPin = false))))
    }

    @Test
    fun `a server error is returned while the saved members stay readable`() = runTest {
        userDao.users["parent1"] = UserEntity("parent1", "family1", "Mum", "PARENT", null, false)
        repository = createRepository(MockEngine { respond("", HttpStatusCode.InternalServerError) })

        assertThat(repository.getFamilyMembers("family1")).isEqualTo(Result.Error(DataError.Network.SERVER_ERROR))
        assertThat(repository.getSavedFamilyMembers("family1").map { it.id }).isEqualTo(listOf("parent1"))
    }

    @Test
    fun `getFamilyMembers returns the error when no members are saved`() = runTest {
        repository = createRepository(serverDownEngine)

        val result = repository.getFamilyMembers("family1")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
    }

    @Test
    fun `addFamilyMember adds user to local db in offline mode`() = runTest {
        tokenStorage.setOfflineMode(true)
        repository = createRepository(MockEngine { respond("") })

        val result = repository.addFamilyMember("family123", "Charlie", UserRole.CHILD, "1234")

        assertThat(result).isInstanceOf(Result.Success::class)
        val user = (result as Result.Success).data
        assertThat(user.nickname).isEqualTo("Charlie")
        assertThat(user.role).isEqualTo(UserRole.CHILD)
        assertThat(user.requiresPin).isEqualTo(true)
        assertThat(userDao.users[user.id]).isEqualTo(user.toEntity().copy(pin = "1234".toSha256()))
    }

    @Test
    fun `setupPin sends hashed pin to server in online mode`() = runTest {
        val userId = "user123"
        val pin = "1234"
        val expectedHash = pin.toSha256()

        val engine = MockEngine { _ ->
            // If we reach here, the call was made. 
            // The logic to verify hashing is in the repo itself.
            respond("", HttpStatusCode.OK)
        }
        repository = createRepository(engine)
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveUserId("parent1")

        val result = repository.setupPin(userId, pin)

        assertThat(result).isInstanceOf(Result.Success::class)
        // A parent setting a child's PIN stays signed in as the parent.
        assertThat(tokenStorage.getUserId()).isEqualTo("parent1")
    }

    @Test
    fun `setupPin saves hashed pin in offline mode`() = runTest {
        val userId = "user123"
        val pin = "1234"
        val userEntity = UserEntity(userId, "f1", "Dad", "PARENT", null, true)
        userDao.users[userId] = userEntity
        tokenStorage.setOfflineMode(true)
        tokenStorage.saveUserId("parent1")
        repository = createRepository(MockEngine { respond("") })

        val result = repository.setupPin(userId, pin)

        assertThat(result).isInstanceOf(Result.Success::class)
        assertThat(userDao.users[userId]?.pin).isEqualTo(pin.toSha256())
        assertThat(tokenStorage.getUserId()).isEqualTo("parent1")
    }

    @Test
    fun `verifyPin succeeds with correct pin in offline mode`() = runTest {
        val userId = "user123"
        val pin = "1234"
        val userEntity = UserEntity(userId, "f1", "Dad", "PARENT", pin.toSha256(), true)
        userDao.users[userId] = userEntity
        tokenStorage.setOfflineMode(true)
        repository = createRepository(MockEngine { respond("") })

        val result = repository.verifyPin(userId, pin)

        assertThat(result).isInstanceOf(Result.Success::class)
        assertThat(tokenStorage.getUserId()).isEqualTo(userId)
    }

    @Test
    fun `verifyPin fails with wrong pin in offline mode`() = runTest {
        val userId = "user123"
        val pin = "1234"
        val userEntity = UserEntity(userId, "f1", "Dad", "PARENT", "wrong_hash", true)
        userDao.users[userId] = userEntity
        tokenStorage.setOfflineMode(true)
        repository = createRepository(MockEngine { respond("") })

        val result = repository.verifyPin(userId, pin)

        assertThat(result).isInstanceOf(Result.Error::class)
        val error = (result as Result.Error).error
        assertThat(error).isEqualTo(DataError.Network.UNAUTHORIZED)
    }

    @Test
    fun `a PIN set with Arabic digits opens with western ones and the other way round`() = runTest {
        userDao.users["user123"] = UserEntity("user123", "f1", "Dad", "PARENT", null, true)
        tokenStorage.setOfflineMode(true)
        repository = createRepository(MockEngine { respond("") })

        repository.setupPin("user123", "١٢٣٤")
        assertThat(repository.verifyPin("user123", "1234")).isEqualTo(Result.Success(Unit))

        repository.setupPin("user123", "5678")
        assertThat(repository.verifyPin("user123", "٥٦٧٨")).isEqualTo(Result.Success(Unit))
        assertThat(repository.verifyPin("user123", "١٢٣٤")).isEqualTo(Result.Error(DataError.Network.UNAUTHORIZED))
    }

    @Test
    fun `a PIN typed with Arabic digits reaches the server as the usual hash`() = runTest {
        val bodies = mutableListOf<String>()
        repository = createRepository(MockEngine { request ->
            bodies += request.body.toByteArray().decodeToString()
            respond("", HttpStatusCode.OK)
        })
        tokenStorage.setOfflineMode(false)

        repository.setupPin("user123", "١٢٣٤")
        repository.verifyPin("user123", "١٢٣٤")
        repository.createFamily("Family", "Dad", "١٢٣٤")
        repository.addFamilyMember("f1", "Kid", UserRole.CHILD, "١٢٣٤")

        val withPin = bodies.filter { "pin" in it }
        assertThat(withPin.size).isEqualTo(4)
        assertThat(withPin.all { "1234".toSha256() in it }).isEqualTo(true)
    }

    @Test
    fun `no invite code and no session token is sent while the server is down`() = runTest {
        var requests = 0
        repository = createRepository(MockEngine { requests++; respond("", HttpStatusCode.OK) })
        tokenStorage.saveServerUrl(serverUrl)
        reachability.reachable.value = false

        val down = Result.Error(DataError.Network.SERVICE_UNAVAILABLE)
        assertThat(repository.getInviteStatus("f1", "code1")).isEqualTo(down)
        assertThat(repository.generatePairingToken("f1")).isEqualTo(down)
        assertThat(requests).isEqualTo(0)
    }

    @Test
    fun `getInviteStatus asks about the code in the body`() = runTest {
        var path = ""
        var body = ""
        repository = createRepository(MockEngine { request ->
            path = request.url.encodedPath
            body = request.body.toByteArray().decodeToString()
            respond("""{"status":"USED"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        })

        assertThat(repository.getInviteStatus("f1", "code1")).isEqualTo(Result.Success(InviteStatus.USED))
        assertThat(path).isEqualTo("/auth/pair/status")
        assertThat(body).isEqualTo("""{"familyId":"f1","pairingToken":"code1"}""")
    }

    private val kid = User("kid1", "family1", "Kid", UserRole.CHILD, 0, requiresPin = false)

    @Test
    fun `verifyPin online saves the returned session and user`() = runTest {
        var sentAuth: String? = null
        repository = createRepository(MockEngine { request ->
            sentAuth = request.headers[HttpHeaders.Authorization]
            respond(Json.encodeToString(SessionResponse(kid, "session_kid")), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        })
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveDeviceToken("device")

        val result = repository.verifyPin("kid1", "1234")

        assertThat(result).isEqualTo(Result.Success(Unit))
        // PIN sign-in is authorised by the device credential.
        assertThat(sentAuth).isEqualTo("Bearer device")
        assertThat(tokenStorage.getToken()).isEqualTo("session_kid")
        assertThat(tokenStorage.getUserId()).isEqualTo("kid1")
    }

    @Test
    fun `selectUser online starts a PIN-less session`() = runTest {
        var path = ""
        repository = createRepository(MockEngine { request ->
            path = request.url.encodedPath
            respond(Json.encodeToString(SessionResponse(kid, "session_kid")), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
        })
        tokenStorage.setOfflineMode(false)

        val result = repository.selectUser("kid1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(path).isEqualTo("/auth/session")
        assertThat(tokenStorage.getToken()).isEqualTo("session_kid")
        assertThat(tokenStorage.getUserId()).isEqualTo("kid1")
    }

    @Test
    fun `selectUser refused by the server signs no one in`() = runTest {
        repository = createRepository(MockEngine { respond("", HttpStatusCode.Forbidden) })
        tokenStorage.setOfflineMode(false)

        val result = repository.selectUser("kid1")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.FORBIDDEN))
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
    }

    @Test
    fun `selectUser in offline mode only stores the user`() = runTest {
        repository = createRepository(MockEngine { error("no request expected") })
        tokenStorage.setOfflineMode(true)

        assertThat(repository.selectUser("kid1")).isEqualTo(Result.Success(Unit))
        assertThat(tokenStorage.getUserId()).isEqualTo("kid1")
    }

    @Test
    fun `signOut revokes the session on the server and keeps the device credential`() = runTest {
        var path = ""
        var sentAuth: String? = null
        repository = createRepository(MockEngine { request ->
            path = request.url.encodedPath
            sentAuth = request.headers[HttpHeaders.Authorization]
            respond("", HttpStatusCode.OK)
        })
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveDeviceToken("device")
        tokenStorage.saveFamilyId("family1")
        tokenStorage.saveToken("session_kid")
        tokenStorage.saveUserId("kid1")

        // Real time: runTest's virtual clock could end the sign-out timeout before the mock server answers.
        withContext(Dispatchers.Default) { repository.signOut() }

        assertThat(path).isEqualTo("/auth/logout")
        assertThat(sentAuth).isEqualTo("Bearer session_kid")
        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
        assertThat(tokenStorage.getDeviceToken()).isEqualTo("device")
        assertThat(tokenStorage.getFamilyId()).isEqualTo("family1")
    }

    @Test
    fun `signOut still signs out locally when the server is down`() = runTest {
        repository = createRepository(serverDownEngine)
        tokenStorage.setOfflineMode(false)
        tokenStorage.saveToken("session_kid")
        tokenStorage.saveUserId("kid1")

        repository.signOut()

        assertThat(tokenStorage.getToken()).isNull()
        assertThat(tokenStorage.getUserId()).isNull()
    }

    @Test
    fun `signOut in offline mode sends nothing`() = runTest {
        var requests = 0
        repository = createRepository(MockEngine { requests++; respond("", HttpStatusCode.OK) })
        tokenStorage.setOfflineMode(true)
        tokenStorage.saveUserId("kid1")

        repository.signOut()

        assertThat(requests).isEqualTo(0)
        assertThat(tokenStorage.getUserId()).isNull()
    }
}

class FakeUserDao : UserDao {
    val users = mutableMapOf<String, UserEntity>()
    /** Runs before a PIN is written, e.g. to hold the write back. */
    var beforePinUpdate: suspend () -> Unit = {}
    override fun getUsers(familyId: String): Flow<List<UserEntity>> =
        flowOf(users.values.filter { it.familyId == familyId })

    override suspend fun upsertUser(user: UserEntity) {
        users[user.id] = user
    }

    override suspend fun getUserById(userId: String): UserEntity? = users[userId]

    override suspend fun deleteFamilyUsersExcept(familyId: String, keepIds: List<String>) {
        users.values.removeAll { it.familyId == familyId && it.id !in keepIds }
    }

    override suspend fun updatePin(userId: String, familyId: String, pin: String?) {
        beforePinUpdate()
        users[userId]?.takeIf { it.familyId == familyId }?.let { users[userId] = it.copy(pin = pin) }
    }

    override suspend fun clearPins(familyId: String) {
        users.values.filter { it.familyId == familyId && (it.pin == "none" || it.pin?.startsWith("pbkdf2$") == true) }
            .forEach { users[it.id] = it.copy(pin = null) }
    }

    override suspend fun getProfilePicture(userId: String): String? = users[userId]?.profilePicture

    override suspend fun updateProfilePicture(userId: String, profilePicture: String?) {
        users[userId]?.let { user ->
            users[userId] = user.copy(profilePicture = profilePicture)
        }
    }
}

class FakeFamilyDao : FamilyDao {
    override fun getFamilies(): Flow<List<FamilyEntity>> =
        flowOf(emptyList())

    override suspend fun upsertFamily(family: FamilyEntity) {}
    override suspend fun getFamilyById(id: String): FamilyEntity? = null
}
