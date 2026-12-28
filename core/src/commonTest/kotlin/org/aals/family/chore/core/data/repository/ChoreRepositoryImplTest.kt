package org.aals.family.chore.core.data.repository

import app.cash.turbine.TurbineTestContext
import app.cash.turbine.test
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasMessage
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondOk
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.remote.ChoreSyncMessage
import org.aals.family.chore.core.data.remote.HttpClientFactory
import org.aals.family.chore.core.data.remote.PulledChores
import org.aals.family.chore.core.data.remote.UnknownStatusChore
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ChoreRepositoryImplTest {

    private lateinit var dao: FakeChoreDao
    private lateinit var dataSource: ScriptedChoreDataSource
    private lateinit var connectivity: FakeReachability
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var repository: ChoreRepositoryImpl

    private val dto = ChoreDto(
        id = "c1", familyId = "family1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1", createdAt = 1L, updatedAt = 1L,
    )

    /** A socket that delivers [dto] and then stays open. */
    private val liveSession: Flow<ChoreSyncMessage> = flow {
        emit(ChoreSyncMessage.ChoreChanged(dto))
        awaitCancellation()
    }

    @BeforeTest
    fun setUp() {
        dao = FakeChoreDao()
        dataSource = ScriptedChoreDataSource()
        connectivity = FakeReachability()
        tokenStorage = FakeTokenStorage()
        tokenStorage.signIn("parent1")
        repository = ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = dataSource,
            choreImageRepository = NoOpChoreImageRepository(),
            proofFiles = testProofFiles(),
            tokenStorage = tokenStorage,
            connectivityRepository = connectivity,
            timeProvider = object : TimeProvider { override fun now() = 42L },
            logger = Logger.withTag("ChoreRepositoryImplTest"),
        )
    }

    @Test
    fun `a dropped socket is recovered - re-checks health and reconnects`() = runTest {
        dataSource.sessions += flow { throw IllegalStateException("EOFException") }
        dataSource.sessions += liveSession

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(dataSource.connectAttempts).isEqualTo(2)
        assertThat(connectivity.healthChecks).isEqualTo(1)
        assertThat(dataSource.getChoresCalls).isEqualTo(0) // the collector pulls on Subscribed
        assertThat(dao.chores["c1"]?.name).isEqualTo("Dishes")
        assertThat(tokenStorage.lastSyncedAt.first()).isEqualTo(42L)
    }

    @Test
    fun `a socket the server closes cleanly is reopened`() = runTest {
        dataSource.sessions += emptyFlow()
        dataSource.sessions += liveSession

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(dataSource.connectAttempts).isEqualTo(2)
    }

    @Test
    fun `reconnects back off exponentially while the server answers health checks`() = runTest {
        dataSource.sessions += flow { throw IllegalStateException("drop 1") }
        dataSource.sessions += flow { throw IllegalStateException("drop 2") }
        dataSource.sessions += liveSession

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            assertThat(currentTime).isEqualTo(3_000L) // 1s + 2s
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `while the server is down the reconnect fires as soon as it is reachable again`() = runTest {
        connectivity.healthy = false
        dataSource.sessions += flow { throw IllegalStateException("server stopped") }
        dataSource.sessions += liveSession
        backgroundScope.launch {
            delay(400)
            connectivity.reachable.value = true
        }

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            assertThat(currentTime).isEqualTo(400L) // not the full 1s backoff
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `no socket is opened while the paired server does not answer - it would send the session token`() = runTest {
        connectivity.healthy = false
        dataSource.sessions += flow { throw IllegalStateException("server stopped") }

        repository.observeRemoteChanges("family1").test {
            delay(600.seconds)
            assertThat(dataSource.connectAttempts).isEqualTo(1)
            // After 0, 1, 3, 7, 15 and 31 seconds, then every 30.
            assertThat(connectivity.healthChecks).isEqualTo(24)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a silent dead socket is closed when the server becomes unreachable and reopened when it is back`() = runTest {
        // The server vanished without closing TCP: the socket neither emits nor fails.
        dataSource.sessions += flow { awaitCancellation() }
        dataSource.sessions += liveSession
        connectivity.healthy = false
        backgroundScope.launch {
            delay(100)
            connectivity.reachable.value = false // health poll notices the outage
            delay(500)
            connectivity.reachable.value = true // server is back
        }

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            assertThat(currentTime).isEqualTo(600L)
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(dataSource.connectAttempts).isEqualTo(2)
    }

    @Test
    fun `a stale unreachable status does not close a newly opened socket`() = runTest {
        connectivity.reachable.value = false
        dataSource.sessions += liveSession

        repository.observeRemoteChanges("family1").test {
            awaitItem()
            advanceTimeBy(60.seconds)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(dataSource.connectAttempts).isEqualTo(1)
    }

    @Test
    fun `cancelling the collector stops reconnecting`() = runTest {
        // Every attempt fails; without cancellation the loop would retry forever.
        dataSource.fallback = flow { throw IllegalStateException("down") }

        repository.observeRemoteChanges("family1").test {
            advanceTimeBy(10.seconds)
            cancelAndIgnoreRemainingEvents()
        }
        val attempts = dataSource.connectAttempts
        advanceTimeBy(60.seconds)

        assertThat(attempts).isEqualTo(dataSource.connectAttempts)
    }

    @Test
    fun `a collector failure is not swallowed or retried`() = runTest {
        dataSource.sessions += liveSession

        assertFailure {
            repository.observeRemoteChanges("family1").collect { throw IllegalStateException("collector broke") }
        }.hasMessage("collector broke")
        assertThat(dataSource.connectAttempts).isEqualTo(1)
    }

    @Test
    fun `offline mode never opens the socket`() = runTest {
        tokenStorage.setOfflineMode(true)

        repository.observeRemoteChanges("family1").test { awaitComplete() }

        assertThat(dataSource.connectAttempts).isEqualTo(0)
    }

    @Test
    fun `a successful sync records the last sync time`() = runTest {
        assertThat(tokenStorage.lastSyncedAt.first()).isNull()

        repository.syncChores("family1")

        assertThat(tokenStorage.lastSyncedAt.first()).isNotNull()
    }

    /** Repository whose PATCH status call is answered by a real [ChoreDataSource] with [status]. */
    private fun repositoryAnsweringStatusWith(status: HttpStatusCode): ChoreRepositoryImpl {
        val client = HttpClient(MockEngine { respond("", status) }) {
            install(ContentNegotiation) { json() }
            defaultRequest { contentType(ContentType.Application.Json) } // as HttpClientFactory does
        }
        val dataSource = ChoreDataSource(
            client,
            baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
            logger = Logger.withTag("StatusDataSource"),
        )
        return ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = dataSource,
            choreImageRepository = NoOpChoreImageRepository(),
            proofFiles = testProofFiles(),
            tokenStorage = tokenStorage,
            connectivityRepository = connectivity,
            timeProvider = object : TimeProvider { override fun now() = 42L },
            logger = Logger.withTag("ChoreRepositoryImplTest"),
        )
    }

    @Test
    fun `status change the server does not know with 404 is undone locally`() = runTest {
        dao.upsertChore(dto.copy(status = ChoreStatus.PENDING_APPROVAL).toEntity())
        val repository = repositoryAnsweringStatusWith(HttpStatusCode.NotFound)

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
    }

    @Test
    fun `status change is kept locally and queued when the server fails ambiguously with 500`() = runTest {
        dao.upsertChore(dto.copy(status = ChoreStatus.PENDING_APPROVAL).toEntity())
        val repository = repositoryAnsweringStatusWith(HttpStatusCode.InternalServerError)

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")

        // Saved locally and sent by the next sync, so not a failure.
        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_UPDATE.name)
    }

    @Test
    fun `system auto-reject of a chore only this device has with 404 stays rejected so it is not retried`() = runTest {
        dao.upsertChore(dto.copy(status = ChoreStatus.PENDING).toEntity())
        val repository = repositoryAnsweringStatusWith(HttpStatusCode.NotFound)

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.REJECTED, adminId = SYSTEM_ACTOR_ID)

        assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.REJECTED.name)
    }

    @Test
    fun `system auto-reject the server refuses as a conflict with 409 is still undone`() = runTest {
        dao.upsertChore(dto.copy(status = ChoreStatus.PENDING).toEntity())
        val repository = repositoryAnsweringStatusWith(HttpStatusCode.Conflict)

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.REJECTED, adminId = SYSTEM_ACTOR_ID)

        assertThat(result).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING.name)
    }

    @Test
    fun `a chore with a status only a newer app knows is hidden - not deleted - and comes back`() = runTest {
        val other = dto.copy(id = "c2", name = "Laundry")
        dataSource.pulled = PulledChores(listOf(dto, other))
        repository.syncChores("family1")

        dataSource.pulled = PulledChores(listOf(other), listOf(UnknownStatusChore("c1", "family1", "ON_HOLD")))
        repository.syncChores("family1")

        assertThat(repository.getChoresForFamily("family1").first().map { it.id }).isEqualTo(listOf("c2"))
        assertThat(dao.chores.getValue("c1").status).isEqualTo("ON_HOLD")

        dataSource.pulled = PulledChores(listOf(dto, other))
        repository.syncChores("family1")
        assertThat(repository.getChoresForFamily("family1").first().map { it.id }).isEqualTo(listOf("c1", "c2"))
    }

    @Test
    fun `an unknown status does not replace a change that is still queued`() = runTest {
        dao.chores["c1"] = dto.toEntity().copy(status = "PENDING_APPROVAL", syncState = "PENDING_UPDATE", pendingAdminId = "child1")
        dataSource.pulled = PulledChores(emptyList(), listOf(UnknownStatusChore("c1", "family1", "ON_HOLD")))

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").status).isEqualTo("PENDING_APPROVAL")
    }

    @Test
    fun `an unknown status from the socket hides the chore and keeps the socket`() = runTest {
        dao.chores["c1"] = dto.toEntity()
        dataSource.sessions += flow {
            emit(ChoreSyncMessage.ChoreWithUnknownStatus(UnknownStatusChore("c1", "family1", "ON_HOLD")))
            awaitCancellation()
        }

        repository.observeRemoteChanges("family1").test {
            awaitChoreChange()
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(repository.getChoresForFamily("family1").first()).isEqualTo(emptyList())
        assertThat(dataSource.connectAttempts).isEqualTo(1)
    }

    @Test
    fun `one unreadable chore in the list leaves the others`() = runTest {
        fun chore(id: String, status: String, extra: String = "") =
            """{"id":"$id","familyId":"family1","name":"Dishes","description":null,"points":10,"status":"$status",""" +
                """"assignedTo":"child1","createdBy":"parent1","createdAt":1,"updatedAt":1$extra}"""
        val list = listOf(
            chore("c1", "PENDING", extra = ""","fromANewerServer":1"""),
            chore("c2", "ON_HOLD"),
            chore("c3", "PENDING", extra = ""","recurrence":"YEARLY""""),
        )
        val source = ChoreDataSource(
            HttpClientFactory.create(
                MockEngine { respond("""{"chores":$list}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) },
                object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
                tokenStorage,
                Logger.withTag("test"),
            ),
            object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
            Logger.withTag("test"),
        )

        val pulled = (source.getChores("family1") as Result.Success).data

        assertThat(pulled.chores).isEqualTo(listOf(dto))
        assertThat(pulled.unknownStatus).isEqualTo(listOf(UnknownStatusChore("c2", "family1", "ON_HOLD")))
        assertThat(source.decodeSyncFrame(chore("c2", "ON_HOLD")))
            .isEqualTo(ChoreSyncMessage.ChoreWithUnknownStatus(UnknownStatusChore("c2", "family1", "ON_HOLD")))
    }

    @Test
    fun `backoff doubles from 1s and is capped at 30s`() {
        val delays = (1..8).map { ChoreRepositoryImpl.reconnectDelay(it).inWholeSeconds }
        assertThat(delays).isEqualTo(listOf(1L, 2L, 4L, 8L, 16L, 30L, 30L, 30L))
    }

    @Test
    fun `malformed frames are skipped and valid frames decode`() {
        assertThat(dataSource.decodeSyncFrame("not json")).isNull()
        assertThat(dataSource.decodeSyncFrame("1")).isNull()
        assertThat(dataSource.decodeSyncFrame("""{"id":"c1"}""")).isNull()
        assertThat(dataSource.decodeSyncFrame("""{"event":"FROM_A_NEWER_SERVER"}""")).isNull()
        val valid = """{"id":"c1","familyId":"family1","name":"Dishes","description":null,"points":10,""" +
            """"status":"PENDING","assignedTo":"child1","createdBy":"parent1","createdAt":1,"updatedAt":1}"""
        assertThat(dataSource.decodeSyncFrame(valid)).isEqualTo(ChoreSyncMessage.ChoreChanged(dto))
        assertThat(dataSource.decodeSyncFrame("""{"event":"SUBSCRIBED"}""")).isEqualTo(ChoreSyncMessage.Subscribed)
        assertThat(dataSource.decodeSyncFrame("""{"event":"LEDGER_CHANGED"}""")).isEqualTo(ChoreSyncMessage.LedgerChanged)
        assertThat(dataSource.decodeSyncFrame("""{"event":"BEHAVIORS_CHANGED"}""")).isEqualTo(ChoreSyncMessage.BehaviorsChanged)
        assertThat(dataSource.decodeSyncFrame("""{"event":"REWARDS_CHANGED"}""")).isEqualTo(ChoreSyncMessage.RewardsChanged)
        assertThat(dataSource.decodeSyncFrame("""{"event":"MEMBERS_CHANGED"}""")).isEqualTo(ChoreSyncMessage.MembersChanged)
    }

    @Test
    fun `ledger - behavior and member notices are passed on without touching the chores`() = runTest {
        dataSource.sessions += flow {
            emit(ChoreSyncMessage.LedgerChanged)
            emit(ChoreSyncMessage.BehaviorsChanged)
            emit(ChoreSyncMessage.RewardsChanged)
            emit(ChoreSyncMessage.MembersChanged)
            awaitCancellation()
        }

        repository.observeRemoteChanges("family1").test {
            assertThat(awaitItem()).isEqualTo(RemoteChange.Ledger)
            assertThat(awaitItem()).isEqualTo(RemoteChange.Behaviors)
            assertThat(awaitItem()).isEqualTo(RemoteChange.Rewards)
            assertThat(awaitItem()).isEqualTo(RemoteChange.Members)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(dao.chores.isEmpty()).isEqualTo(true)
    }

    @Test
    fun `every connect is reported and ends the backoff`() = runTest {
        val dropsAfterConnect = flow {
            emit(ChoreSyncMessage.Subscribed)
            throw IllegalStateException("drop")
        }
        dataSource.sessions += List(3) { dropsAfterConnect }

        repository.observeRemoteChanges("family1").test {
            repeat(3) { assertThat(awaitItem()).isEqualTo(RemoteChange.Subscribed) }
            assertThat(currentTime).isEqualTo(2_000L) // 1s each, not 1s + 2s
            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun TurbineTestContext<RemoteChange>.awaitChoreChange() {
        assertThat(awaitItem()).isEqualTo(RemoteChange.Chore)
    }
}

/** Each [observeChoreSync] call opens the next scripted session; afterwards [fallback] (open forever by default). */
private class ScriptedChoreDataSource : ChoreDataSource(
    HttpClient(MockEngine { respondOk() }),
    baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
    logger = Logger.withTag("ScriptedChoreDataSource"),
) {
    val sessions = ArrayDeque<Flow<ChoreSyncMessage>>()
    var fallback: Flow<ChoreSyncMessage> = flow { awaitCancellation() }
    var connectAttempts = 0
    var getChoresCalls = 0

    override fun observeChoreSync(familyId: String): Flow<ChoreSyncMessage> {
        connectAttempts++
        return sessions.removeFirstOrNull() ?: fallback
    }

    var pulled = PulledChores(emptyList())
    override suspend fun getChores(familyId: String, userId: String?): Result<PulledChores, DataError.Network> {
        getChoresCalls++
        return Result.Success(pulled)
    }
}

internal class FakeReachability : ConnectivityRepository {
    val reachable = MutableStateFlow(true)
    var healthy = true
    var healthChecks = 0
    override val isServerReachable: Flow<Boolean> = reachable
    override suspend fun checkHealth(): Result<Unit, DataError.Network> {
        healthChecks++
        reachable.value = healthy
        return if (healthy) Result.Success(Unit) else Result.Error(DataError.Network.NO_INTERNET)
    }
}

internal class FakeChoreDao : ChoreDao {
    val chores = mutableMapOf<String, ChoreEntity>()
    override fun getChores(familyId: String): Flow<List<ChoreEntity>> = flow { emit(chores.values.toList()) }
    override fun getChoresForUser(userId: String): Flow<List<ChoreEntity>> =
        flow { emit(chores.values.filter { it.assignedTo == userId }) }
    override suspend fun getChoreById(choreId: String, familyId: String): ChoreEntity? = chores[choreId]
    override suspend fun upsertChore(chore: ChoreEntity) { chores[chore.id] = chore }
    override suspend fun updateChoreIcon(choreId: String, familyId: String, iconName: String) {
        chores[choreId]?.let { chores[choreId] = it.copy(iconName = iconName) }
    }
    override suspend fun updateOwnPicture(choreId: String, familyId: String, iconName: String, unsentPicture: String?) {
        chores[choreId]?.let { chores[choreId] = it.copy(iconName = iconName, unsentPicture = unsentPicture) }
    }
    override suspend fun getChoresWithUnsentPicture(familyId: String): List<ChoreEntity> = chores.values.filter {
        it.unsentPicture != null && it.unsentPicture == it.iconName && it.syncState != SyncState.PENDING_CREATE.name
    }
    override suspend fun clearUnsentPicture(choreId: String, familyId: String) {
        chores[choreId]?.let { chores[choreId] = it.copy(unsentPicture = null) }
    }
    override suspend fun getChoreIcon(choreId: String, familyId: String): String? = chores[choreId]?.iconName
    override suspend fun countChoresWithIcon(iconName: String): Int = chores.values.count { it.iconName == iconName }
    override suspend fun getPendingChores(familyId: String): List<ChoreEntity> =
        chores.values.filter { it.familyId == familyId && it.syncState != SyncState.SYNCED.name }.sortedBy { it.createdAt }
    override suspend fun deleteChore(choreId: String, familyId: String) {
        if (chores[choreId]?.familyId == familyId) chores.remove(choreId)
    }
}

internal class NoOpChoreImageRepository : ChoreImageRepository {
    override suspend fun getChoreImage(familyId: String, choreId: String): String? = null
    override suspend fun saveCustomPicture(familyId: String, choreId: String, imageBytes: ByteArray, awaitsUpload: Boolean): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun findPicture(filePath: String): String? = filePath
    override suspend fun savePreset(familyId: String, choreId: String, presetKey: String, awaitsUpload: Boolean): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun downloadPicture(familyId: String, choreId: String, serverName: String): Result<String, DataError> =
        Result.Error(DataError.Network.NOT_FOUND)
    override suspend fun deletePicture(filePath: String) = Unit
    override suspend fun saveTempImage(imageBytes: ByteArray): Result<String, DataError> = Result.Success("")
    override suspend fun clearTempImage(filePath: String) = Unit
    override suspend fun saveCustomPictureFromPath(familyId: String, choreId: String, filePath: String, awaitsUpload: Boolean): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun uploadSavedPicture(familyId: String, choreId: String, filePath: String, sessionToken: String): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun sendPreset(familyId: String, choreId: String, iconName: String, sessionToken: String): EmptyResult<DataError> = Result.Success(Unit)
}
