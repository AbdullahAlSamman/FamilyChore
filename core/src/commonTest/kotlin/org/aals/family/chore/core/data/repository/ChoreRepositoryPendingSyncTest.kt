package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.remote.BaseUrlProvider
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.ChoresResponse
import org.aals.family.chore.core.data.remote.dto.CreateChoreRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.localIsoDayOfWeek
import org.aals.family.chore.core.domain.util.localMinutesOfDay
import kotlin.test.BeforeTest
import kotlin.test.Test

/**
 * T51: chores and status changes that did not reach the server stay queued in Room and are sent by the
 * next sync, through a real [ChoreDataSource] on a scripted server.
 */
class ChoreRepositoryPendingSyncTest {

    private lateinit var dao: FakeChoreDao
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var server: ScriptedChoreServer
    private lateinit var repository: ChoreRepositoryImpl
    private var now = 1_000L

    private val chore = Chore(
        id = "c1", familyId = "family1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1", createdAt = 1L, updatedAt = 1L,
    )

    @BeforeTest
    fun setUp() {
        dao = FakeChoreDao()
        tokenStorage = FakeTokenStorage()
        server = ScriptedChoreServer()
        repository = ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = server.dataSource(),
            choreImageRepository = NoOpChoreImageRepository(),
            tokenStorage = tokenStorage,
            connectivityRepository = FakeReachability(),
            timeProvider = object : TimeProvider { override fun now() = now },
            logger = Logger.withTag("ChoreRepositoryPendingSyncTest"),
        )
    }

    @Test
    fun `a chore the server cannot receive is kept, queued and reported as saved`() = runTest {
        server.down = true

        val result = repository.createChore(chore)

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `the next sync sends the queued chore before pulling, and a later status change succeeds`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false

        assertThat(repository.syncChores("family1")).isEqualTo(Result.Success(Unit))

        assertThat(server.calls).containsExactly("POST c1", "GET")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)

        val update = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)

        assertThat(update).isEqualTo(Result.Success(Unit))
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a status change on a chore the server never got sends the create first`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(server.calls).containsExactly("POST c1", "PATCH c1 PENDING_APPROVAL")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a queued status change is sent with the time it was made, not the time of the sync`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        server.down = true
        now = ACTION_TIME
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        server.down = false
        now = ACTION_TIME + 5 * 60 * 60 * 1000L // five hours later

        repository.syncChores("family1")

        val sent = server.statusRequests.last()
        assertThat(sent.newStatus).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(sent.adminId).isEqualTo("child1")
        assertThat(sent.clientMinutesOfDay).isEqualTo(localMinutesOfDay(ACTION_TIME))
        assertThat(sent.clientIsoDayOfWeek).isEqualTo(localIsoDayOfWeek(ACTION_TIME))
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dao.chores.getValue("c1").pendingActionAt).isNull()
    }

    @Test
    fun `a status change made before the create reached the server is sent after the create`() = runTest {
        server.down = true
        repository.createChore(chore)
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)
        server.down = false

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("POST c1", "PATCH c1 PENDING_APPROVAL", "GET")
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a pull while the change is still queued does not overwrite it`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        server.down = true
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)
        // The server answers reads again but still fails the write (5xx): the change stays queued.
        server.down = false
        server.statusAnswer = HttpStatusCode.InternalServerError

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_UPDATE.name)
    }

    @Test
    fun `a queued chore the server refuses is removed, reported and not sent again`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false
        server.createAnswer = HttpStatusCode.BadRequest

        repository.refusedChanges.test {
            repository.syncChores("family1")

            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreCreate("family1", "Dishes"))
        }
        assertThat(dao.chores.containsKey("c1")).isEqualTo(false)

        repository.syncChores("family1")
        assertThat(server.calls.count { it.startsWith("POST") }).isEqualTo(1)
    }

    @Test
    fun `a chore refused at once is removed, reported and returned as the error`() = runTest {
        server.createAnswer = HttpStatusCode.Conflict

        repository.refusedChanges.test {
            val result = repository.createChore(chore)

            assertThat(result).isEqualTo(Result.Error(DataError.Network.CONFLICT))
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreCreate("family1", "Dishes"))
        }
        assertThat(dao.chores.containsKey("c1")).isEqualTo(false)
    }

    @Test
    fun `a queued status change the server refuses is reported and the server status is pulled`() = runTest {
        server.chores["c1"] = chore.toDto(status = ChoreStatus.APPROVED)
        dao.upsertChore(chore.toEntity())
        server.down = true
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)
        server.down = false
        server.statusAnswer = HttpStatusCode.Conflict

        repository.refusedChanges.test {
            repository.syncChores("family1")

            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreStatusChange("family1", "Dishes"))
        }
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a status change on a queued chore whose create is refused removes it and reports once`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false
        server.createAnswer = HttpStatusCode.BadRequest

        repository.refusedChanges.test {
            val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)

            // The dashboard turns NOT_FOUND into "never saved on the server"; no second message.
            assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
            expectNoEvents()
        }
        assertThat(dao.chores.containsKey("c1")).isEqualTo(false)
    }

    @Test
    fun `sending stops at the first queued chore the server does not take`() = runTest {
        server.down = true
        repository.createChore(chore)
        repository.createChore(chore.copy(id = "c2", createdAt = 2L))
        server.down = false
        server.createAnswer = HttpStatusCode.InternalServerError

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("POST c1", "GET")
        assertThat(dao.chores.getValue("c2").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a refusal found with no dashboard open is delivered to the next collector`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false
        server.createAnswer = HttpStatusCode.Conflict

        repository.syncChores("family1") // e.g. the Android background sync

        repository.refusedChanges.test {
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreCreate("family1", "Dishes"))
        }
    }

    @Test
    fun `offline mode saves chores as synced and never talks to the server`() = runTest {
        tokenStorage.setOfflineMode(true)

        repository.createChore(chore)
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL)
        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(server.calls).isEqualTo(emptyList())
    }

    private fun Chore.toDto(status: ChoreStatus = this.status) = ChoreDto(
        id = id, familyId = familyId, name = name, description = description, points = points,
        status = status, assignedTo = assignedTo, createdBy = createdBy, createdAt = createdAt, updatedAt = updatedAt,
    )

    private companion object {
        /** 2026-12-20 08:30 UTC. */
        const val ACTION_TIME = 1_797_755_400_000L
    }
}

/**
 * A chore server in memory: create (idempotent by id), status change and list. While [down] every call
 * answers 503, which the repository treats as "not sent yet".
 */
private class ScriptedChoreServer {
    var down = false
    var createAnswer: HttpStatusCode? = null
    var statusAnswer: HttpStatusCode? = null
    val chores = linkedMapOf<String, ChoreDto>()
    val calls = mutableListOf<String>()
    val statusRequests = mutableListOf<UpdateChoreStatusRequest>()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf("Content-Type", ContentType.Application.Json.toString())

    fun dataSource(): ChoreDataSource {
        val client = HttpClient(MockEngine { request ->
            if (down) return@MockEngine respond("", HttpStatusCode.ServiceUnavailable)
            val body = request.body.toByteArray().decodeToString()
            when (request.method) {
                HttpMethod.Post -> {
                    val create = json.decodeFromString<CreateChoreRequest>(body)
                    calls += "POST ${create.id}"
                    createAnswer?.let { return@MockEngine respond("", it) }
                    val dto = chores.getOrPut(create.id!!) {
                        ChoreDto(
                            id = create.id!!, familyId = create.familyId, name = create.name,
                            description = create.description, points = create.points, status = ChoreStatus.PENDING,
                            assignedTo = create.assignedTo, createdBy = create.createdBy, createdAt = 1L, updatedAt = 1L,
                        )
                    }
                    respond(json.encodeToString(dto), HttpStatusCode.Created, jsonHeaders)
                }
                HttpMethod.Patch -> {
                    val change = json.decodeFromString<UpdateChoreStatusRequest>(body)
                    calls += "PATCH ${change.choreId} ${change.newStatus}"
                    statusRequests += change
                    statusAnswer?.let { return@MockEngine respond("", it) }
                    val current = chores[change.choreId] ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                    chores[change.choreId] = current.copy(status = change.newStatus)
                    respond("", HttpStatusCode.OK)
                }
                else -> {
                    calls += "GET"
                    respond(json.encodeToString(ChoresResponse(chores.values.toList())), HttpStatusCode.OK, jsonHeaders)
                }
            }
        }) {
            install(ContentNegotiation) { json() }
            defaultRequest { contentType(ContentType.Application.Json) } // as HttpClientFactory does
        }
        return ChoreDataSource(
            client,
            baseUrlProvider = object : BaseUrlProvider { override suspend fun getBaseUrl() = "http://localhost:8080" },
            logger = Logger.withTag("ScriptedChoreServer"),
        )
    }
}
