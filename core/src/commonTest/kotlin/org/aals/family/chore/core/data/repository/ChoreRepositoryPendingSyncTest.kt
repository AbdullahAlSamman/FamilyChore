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
import io.ktor.http.HttpHeaders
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
import org.aals.family.chore.core.data.remote.dto.SERVER_RECORDS_POINTS_HEADER
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.test.BeforeTest
import kotlin.test.Test

/** Unsent changes stay queued in Room until the next sync (real [ChoreDataSource], scripted server). */
class ChoreRepositoryPendingSyncTest {

    private lateinit var dao: FakeChoreDao
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var server: ScriptedChoreServer
    private lateinit var pictures: RecordingPictureUploads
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
        tokenStorage.signIn("parent1")
        server = ScriptedChoreServer()
        pictures = RecordingPictureUploads(server.calls)
        repository = ChoreRepositoryImpl(
            choreDao = dao,
            choreDataSource = server.dataSource(),
            choreImageRepository = pictures,
            proofFiles = testProofFiles(),
            tokenStorage = tokenStorage,
            connectivityRepository = FakeReachability(),
            timeProvider = object : TimeProvider { override fun now() = now },
            logger = Logger.withTag("ChoreRepositoryPendingSyncTest"),
        )
    }

    @Test
    fun `a chore the server cannot receive is kept - queued and reported as saved`() = runTest {
        server.down = true

        val result = repository.createChore(chore)

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `the next sync sends the queued chore before pulling - and a later status change succeeds`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false

        assertThat(repository.syncChores("family1")).isEqualTo(Result.Success(Unit))

        assertThat(server.calls).containsExactly("POST c1", "GET")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)

        val update = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")

        assertThat(update).isEqualTo(Result.Success(Unit))
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a queued chore reaches the server with its penalty and comes back with it`() = runTest {
        server.down = true
        repository.createChore(chore.copy(penalty = 7))
        server.down = false

        repository.syncChores("family1")

        assertThat(server.chores.getValue("c1").penalty).isEqualTo(7)
        assertThat(dao.chores.getValue("c1").penalty).isEqualTo(7)
    }

    @Test
    fun `a status change on a chore the server never got sends the create first`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(server.calls).containsExactly("POST c1", "PATCH c1 PENDING_APPROVAL")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a queued status change is sent without a time - the server uses its own clock`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        server.down = true
        now = ACTION_TIME
        tokenStorage.signIn("child1")
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        server.down = false
        now = ACTION_TIME + 5 * 60 * 60 * 1000L // five hours later

        repository.syncChores("family1")

        val sent = server.statusRequests.last()
        assertThat(sent.newStatus).isEqualTo(ChoreStatus.PENDING_APPROVAL)
        assertThat(sent.adminId).isEqualTo("child1")
        assertThat(sent.clientMinutesOfDay).isNull()
        assertThat(sent.clientIsoDayOfWeek).isNull()
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dao.chores.getValue("c1").pendingActionAt).isNull()
    }

    @Test
    fun `a status change made before the create reached the server is sent after the create`() = runTest {
        server.down = true
        repository.createChore(chore)
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")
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
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")
        // Reads work, the write still fails (5xx): the change stays queued.
        server.down = false
        server.statusAnswer = HttpStatusCode.InternalServerError

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_UPDATE.name)
    }

    @Test
    fun `a queued chore the server refuses is removed - reported and not sent again`() = runTest {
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
    fun `a chore refused at once is removed and returned as the error - without a second report`() = runTest {
        server.createAnswer = HttpStatusCode.Conflict

        repository.refusedChanges.test {
            val result = repository.createChore(chore)

            assertThat(result).isEqualTo(Result.Error(DataError.Network.CONFLICT))
            expectNoEvents()
        }
        assertThat(dao.chores.containsKey("c1")).isEqualTo(false)
    }

    @Test
    fun `a queued status change the server refuses is reported and the server status is pulled`() = runTest {
        server.chores["c1"] = chore.toDto(status = ChoreStatus.APPROVED)
        dao.upsertChore(chore.toEntity())
        server.down = true
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")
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
            val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")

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

        repository.syncChores("family1") // like the Android background sync

        repository.refusedChanges.test {
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreCreate("family1", "Dishes"))
        }
    }

    @Test
    fun `a refused queued status goes back to the server status even when the pull fails`() = runTest {
        server.chores["c1"] = chore.toDto(status = ChoreStatus.PENDING_APPROVAL)
        dao.upsertChore(chore.toEntity().copy(status = ChoreStatus.PENDING_APPROVAL.name))
        server.down = true
        repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")
        server.down = false
        server.statusAnswer = HttpStatusCode.Conflict
        server.listAnswer = HttpStatusCode.InternalServerError

        repository.refusedChanges.test {
            repository.syncChores("family1")

            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreStatusChange("family1", "Dishes"))
        }
        // SYNCED with the server's status: a bonus held for APPROVED is cancelled, not sent.
        val row = dao.chores.getValue("c1")
        assertThat(row.status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)
        assertThat(row.syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(row.confirmedStatus).isNull()
    }

    @Test
    fun `a new status after a refused earlier status on a just-created chore is applied`() = runTest {
        server.down = true
        repository.createChore(chore)
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")
        server.down = false
        server.refuseStatus = ChoreStatus.PENDING_APPROVAL to HttpStatusCode.BadRequest

        repository.refusedChanges.test {
            val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.REJECTED, adminId = "parent1")

            assertThat(result).isEqualTo(Result.Success(Unit))
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreStatusChange("family1", "Dishes"))
            expectNoEvents()
        }
        assertThat(server.calls).containsExactly("POST c1", "PATCH c1 PENDING_APPROVAL", "PATCH c1 REJECTED")
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.REJECTED)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.REJECTED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a system status change on a queued chore whose create is refused is reported`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false
        server.createAnswer = HttpStatusCode.Conflict

        repository.refusedChanges.test {
            val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.REJECTED, adminId = SYSTEM_ACTOR_ID)

            assertThat(result).isEqualTo(Result.Error(DataError.Network.NOT_FOUND))
            assertThat(awaitItem()).isEqualTo(RefusedChange.ChoreCreate("family1", "Dishes"))
        }
        assertThat(dao.chores.containsKey("c1")).isEqualTo(false)
    }

    @Test
    fun `a queued create sends no device path and uploads the picture after the create`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateOwnPicture("c1", "family1", PICTURE, unsentPicture = PICTURE)
        server.down = false

        repository.syncChores("family1")

        assertThat(server.creates.single().iconName).isNull()
        assertThat(server.calls).containsExactly("POST c1", "UPLOAD c1 $PICTURE", "GET")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dao.chores.getValue("c1").iconName).isEqualTo(PICTURE)
    }

    @Test
    fun `a picture upload that does not get through keeps the create queued`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateChoreIcon("c1", "family1", PICTURE)
        server.down = false
        pictures.answer = Result.Error(DataError.Network.REQUEST_TIMEOUT)

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)

        pictures.answer = Result.Success(Unit)
        repository.syncChores("family1")

        assertThat(server.calls.filter { it.startsWith("UPLOAD") }).containsExactly("UPLOAD c1 $PICTURE", "UPLOAD c1 $PICTURE")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a preset changed after a create whose answer was lost is sent after the resent create`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateOwnPicture("c1", "family1", "bundled:laundry", unsentPicture = "bundled:laundry")
        server.down = false
        server.chores["c1"] = chore.toEntity().toChore().let {
            ChoreDto(
                id = it.id, familyId = it.familyId, name = it.name, description = it.description, points = it.points,
                status = it.status, assignedTo = it.assignedTo, createdBy = it.createdBy, createdAt = 1L, updatedAt = 1L,
                iconName = "bundled:clean",
            )
        }

        pictures.onPreset = { id, icon -> server.chores[id] = server.chores.getValue(id).copy(iconName = icon) }
        server.onCreate = { pictures.answer = Result.Error(DataError.Network.REQUEST_TIMEOUT) }

        repository.syncChores("family1")
        assertThat(dao.chores.getValue("c1").iconName).isEqualTo("bundled:laundry")
        pictures.answer = Result.Success(Unit)
        repository.syncChores("family1")

        assertThat(server.creates.size).isEqualTo(1)
        assertThat(server.chores.getValue("c1").iconName).isEqualTo("bundled:laundry")
        assertThat(dao.chores.getValue("c1").iconName).isEqualTo("bundled:laundry")
        assertThat(dao.chores.getValue("c1").unsentPicture).isNull()
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a refused picture upload keeps the chore without it`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateChoreIcon("c1", "family1", PICTURE)
        server.down = false
        pictures.answer = Result.Error(DataError.Network.BAD_REQUEST)

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(server.calls.count { it.startsWith("UPLOAD") }).isEqualTo(1)
    }

    @Test
    fun `a picture the server will never take does not block the queue`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateChoreIcon("c1", "family1", PICTURE)
        repository.createChore(chore.copy(id = "c2", createdAt = 2L))
        server.down = false
        pictures.answer = Result.Error(DataError.Network.PAYLOAD_TOO_LARGE)

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("POST c1", "UPLOAD c1 $PICTURE", "POST c2", "GET")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dao.chores.getValue("c1").iconName).isEqualTo(PICTURE)
        assertThat(dao.chores.getValue("c2").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `with no one signed in nothing is sent and nothing is deleted`() = runTest {
        server.down = true
        repository.createChore(chore)
        server.down = false
        tokenStorage.clearAuth()

        repository.syncChores("family1")

        assertThat(server.calls).isEqualTo(emptyList())
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `signing out during a sync keeps the unsent changes queued`() = runTest {
        server.down = true
        repository.createChore(chore)
        repository.createChore(chore.copy(id = "c2", createdAt = 2L))
        server.down = false
        tokenStorage.saveDeviceToken("device")
        server.onCreate = { id ->
            if (id == "c1") {
                tokenStorage.clearAuth()
                server.endedSessions += "session-parent1"
            }
        }

        repository.refusedChanges.test {
            repository.syncChores("family1")
            expectNoEvents()
        }

        // Never sent as the device: that is refused with 403 and would delete the chore.
        assertThat(server.authorizations.filterNotNull().toSet()).isEqualTo(setOf("Bearer session-parent1"))
        assertThat(dao.chores.getValue("c2").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a status change made after signing out waits for its user`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        tokenStorage.clearAuth()

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(server.calls).isEqualTo(emptyList())

        tokenStorage.signIn("child1")
        repository.syncChores("family1")
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL)
    }

    @Test
    fun `a picture upload cut off by signing out keeps the create queued`() = runTest {
        server.down = true
        repository.createChore(chore)
        dao.updateChoreIcon("c1", "family1", PICTURE)
        server.down = false
        pictures.answer = Result.Error(DataError.Network.UNAUTHORIZED)

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
        assertThat(pictures.sessionTokens).containsExactly("session-parent1")
    }

    @Test
    fun `an instance from the server shows its template's picture saved on this device`() = runTest {
        dao.upsertChore(chore.toEntity().copy(iconName = PICTURE))
        server.chores["c1"] = chore.toDto().copy(iconName = "uuid_c1_1.jpg")
        server.chores["c1_1"] = chore.copy(id = "c1_1").toDto().copy(parentChoreId = "c1", iconName = "uuid_c1_1.jpg")
        server.chores["c1_2"] = chore.copy(id = "c1_2").toDto().copy(parentChoreId = "c1", iconName = "bundled:clean")

        repository.syncChores("family1")

        assertThat(dao.chores.getValue("c1_1").iconName).isEqualTo(PICTURE)
        assertThat(dao.chores.getValue("c1_2").iconName).isEqualTo("bundled:clean")
    }

    @Test
    fun `another user's queued change waits without holding back the signed-in user's`() = runTest {
        val other = chore.copy(id = "c2", assignedTo = "child2")
        server.chores["c1"] = chore.toDto()
        server.chores["c2"] = other.toDto()
        dao.upsertChore(chore.toEntity())
        dao.upsertChore(other.toEntity())
        server.down = true
        tokenStorage.signIn("child1")
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        tokenStorage.signIn("child2")
        now += 1
        repository.updateChoreStatus("family1", "c2", ChoreStatus.PENDING_APPROVAL, adminId = "child2")
        server.down = false

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("PATCH c2 PENDING_APPROVAL", "GET")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.PENDING_UPDATE.name)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING_APPROVAL.name)

        tokenStorage.signIn("child1")
        repository.syncChores("family1")

        assertThat(server.statusRequests.last().adminId).isEqualTo("child1")
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `changes the device made for itself before server upkeep are dropped unreported`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(
            chore.toEntity().copy(
                status = ChoreStatus.REJECTED.name, syncState = SyncState.PENDING_UPDATE.name,
                pendingAdminId = SYSTEM_ACTOR_ID, pendingActionAt = 5L, confirmedStatus = ChoreStatus.PENDING.name,
            )
        )
        dao.upsertChore(
            chore.toEntity().copy(id = "t1_2026-12-21", parentChoreId = "t1", syncState = SyncState.PENDING_CREATE.name)
        )

        repository.refusedChanges.test {
            repository.syncChores("family1")
            expectNoEvents()
        }

        assertThat(server.calls).containsExactly("GET")
        assertThat(dao.chores.containsKey("t1_2026-12-21")).isEqualTo(false)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a new status replaces another user's queued status on the same chore`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        server.down = true
        tokenStorage.signIn("child1")
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        server.down = false
        tokenStorage.signIn("parent1")

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.REJECTED, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(server.calls).containsExactly("PATCH c1 REJECTED")
        assertThat(server.statusRequests.single().adminId).isEqualTo("parent1")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.REJECTED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    /** The child submitted while the server was down; then the parent signed in on the same device. */
    private suspend fun childSubmissionQueuedThenParentSignsIn() {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        server.down = true
        tokenStorage.signIn("child1")
        now = ACTION_TIME
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        tokenStorage.signIn("parent1")
        now = ACTION_TIME + 5 * 60 * 60 * 1000L
    }

    @Test
    fun `a submission delivered after its window is undone - reported once and not sent again`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())
        tokenStorage.signIn("child1")
        server.down = true
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        server.down = false
        server.refuseStatus = ChoreStatus.PENDING_APPROVAL to HttpStatusCode.BadRequest
        server.refuseBody = """{"message":"Late","code":"OUTSIDE_TIME_WINDOW"}"""

        repository.refusedChanges.test {
            repository.syncChores("family1")
            awaitItem()
            repository.syncChores("family1")
            expectNoEvents()
        }

        assertThat(server.calls.count { it == "PATCH c1 PENDING_APPROVAL" }).isEqualTo(1)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `approving a child's queued submission sends the submission first`() = runTest {
        childSubmissionQueuedThenParentSignsIn()
        server.down = false

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(server.calls).containsExactly("PATCH c1 PENDING_APPROVAL", "PATCH c1 APPROVED")
        assertThat(server.recordsPoints).containsExactly(true, true)
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `an approval made while the server is down still sends the child's submission first`() = runTest {
        childSubmissionQueuedThenParentSignsIn()
        repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")
        server.down = false

        repository.refusedChanges.test {
            repository.syncChores("family1")
            expectNoEvents()
        }

        assertThat(server.calls).containsExactly("PATCH c1 PENDING_APPROVAL", "PATCH c1 APPROVED", "GET")
        assertThat(server.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `an approval of a submission the server refuses is undone and returned as the error`() = runTest {
        childSubmissionQueuedThenParentSignsIn()
        server.down = false
        server.refuseStatus = ChoreStatus.PENDING_APPROVAL to HttpStatusCode.BadRequest // outside the active window

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.VALIDATION_ERROR))
        assertThat(server.calls).containsExactly("PATCH c1 PENDING_APPROVAL")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `approving a chore nobody submitted does not submit it`() = runTest {
        server.chores["c1"] = chore.toDto()
        dao.upsertChore(chore.toEntity())

        val result = repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")

        assertThat(result).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        assertThat(server.calls).containsExactly("PATCH c1 APPROVED")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.PENDING.name)
    }

    @Test
    fun `an approval whose submission got through but whose answer was lost is only resent as approval`() = runTest {
        childSubmissionQueuedThenParentSignsIn()
        server.down = false
        server.refuseStatus = ChoreStatus.APPROVED to HttpStatusCode.InternalServerError
        repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")
        // The server did apply it.
        server.chores["c1"] = chore.toDto(status = ChoreStatus.APPROVED)
        server.refuseStatus = null
        server.calls.clear()

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("PATCH c1 APPROVED", "GET")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED.name)
        assertThat(dao.chores.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a submitted and approved chore whose create is still queued is sent in order`() = runTest {
        server.down = true
        repository.createChore(chore)
        tokenStorage.signIn("child1")
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "child1")
        tokenStorage.signIn("parent1")
        now += 1
        repository.updateChoreStatus("family1", "c1", ChoreStatus.APPROVED, adminId = "parent1")
        server.down = false

        repository.syncChores("family1")

        assertThat(server.calls).containsExactly("POST c1", "PATCH c1 PENDING_APPROVAL", "PATCH c1 APPROVED", "GET")
        assertThat(dao.chores.getValue("c1").status).isEqualTo(ChoreStatus.APPROVED.name)
    }

    @Test
    fun `offline mode saves chores as synced and never talks to the server`() = runTest {
        tokenStorage.setOfflineMode(true)

        repository.createChore(chore)
        repository.updateChoreStatus("family1", "c1", ChoreStatus.PENDING_APPROVAL, adminId = "parent1")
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
        const val PICTURE = "/data/files/chore_images/c1_1.jpg"
    }
}

/** In-memory chore server: create (idempotent by id), status change, list; while [down] every call answers 503. */
private class ScriptedChoreServer {
    var down = false
    var createAnswer: HttpStatusCode? = null
    var statusAnswer: HttpStatusCode? = null
    var listAnswer: HttpStatusCode? = null
    var refuseStatus: Pair<ChoreStatus, HttpStatusCode>? = null
    var refuseBody = ""
    val chores = linkedMapOf<String, ChoreDto>()
    val calls = mutableListOf<String>()
    val statusRequests = mutableListOf<UpdateChoreStatusRequest>()
    val creates = mutableListOf<CreateChoreRequest>()
    /** Whether each status change left its points to the server. */
    val recordsPoints = mutableListOf<Boolean>()
    val authorizations = mutableListOf<String?>()
    /** Session tokens signed out on the server: answered 401. */
    val endedSessions = mutableSetOf<String>()
    /** Runs while a create is being answered. */
    var onCreate: suspend (String?) -> Unit = {}
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf("Content-Type", ContentType.Application.Json.toString())

    /** Same rules as the server's `isValidTransition` (`ChoreRules.kt`). */
    private fun allows(current: ChoreStatus, new: ChoreStatus): Boolean = current == new || when (current) {
        ChoreStatus.PENDING, ChoreStatus.IN_PROGRESS -> new != ChoreStatus.APPROVED && new != ChoreStatus.PENDING
        ChoreStatus.PENDING_APPROVAL -> new in setOf(ChoreStatus.APPROVED, ChoreStatus.REJECTED, ChoreStatus.PENDING)
        ChoreStatus.COMPLETED -> new in setOf(ChoreStatus.APPROVED, ChoreStatus.REJECTED)
        ChoreStatus.APPROVED, ChoreStatus.REJECTED, ChoreStatus.EXCUSED -> false
    }

    fun dataSource(): ChoreDataSource {
        val client = HttpClient(MockEngine { request ->
            if (down) return@MockEngine respond("", HttpStatusCode.ServiceUnavailable)
            val authorization = request.headers[HttpHeaders.Authorization]
            if (request.method != HttpMethod.Get) authorizations += authorization
            if (authorization?.removePrefix("Bearer ") in endedSessions) return@MockEngine respond("", HttpStatusCode.Unauthorized)
            val body = request.body.toByteArray().decodeToString()
            when (request.method) {
                HttpMethod.Post -> {
                    val create = json.decodeFromString<CreateChoreRequest>(body)
                    calls += "POST ${create.id}"
                    creates += create
                    onCreate(create.id)
                    createAnswer?.let { return@MockEngine respond("", it) }
                    val dto = chores.getOrPut(create.id!!) {
                        ChoreDto(
                            id = create.id!!, familyId = create.familyId, name = create.name,
                            description = create.description, points = create.points, status = ChoreStatus.PENDING,
                            assignedTo = create.assignedTo, createdBy = create.createdBy, createdAt = 1L, updatedAt = 1L,
                            penalty = create.penalty,
                        )
                    }
                    respond(json.encodeToString(dto), HttpStatusCode.Created, jsonHeaders)
                }
                HttpMethod.Patch -> {
                    val change = json.decodeFromString<UpdateChoreStatusRequest>(body)
                    calls += "PATCH ${change.choreId} ${change.newStatus}"
                    statusRequests += change
                    recordsPoints += request.headers[SERVER_RECORDS_POINTS_HEADER] != null
                    statusAnswer?.let { return@MockEngine respond("", it) }
                    refuseStatus?.takeIf { it.first == change.newStatus }?.let { return@MockEngine respond(refuseBody, it.second, jsonHeaders) }
                    val current = chores[change.choreId] ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                    if (!allows(current.status, change.newStatus)) return@MockEngine respond("", HttpStatusCode.Conflict)
                    chores[change.choreId] = current.copy(status = change.newStatus)
                    respond("", HttpStatusCode.OK)
                }
                else -> {
                    calls += "GET"
                    listAnswer?.let { return@MockEngine respond("", it) }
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

/** Logs picture uploads in the server's call log to check their order against the create. */
private class RecordingPictureUploads(
    private val calls: MutableList<String>,
) : ChoreImageRepository by NoOpChoreImageRepository() {
    var answer: EmptyResult<DataError> = Result.Success(Unit)
    var onPreset: (choreId: String, iconName: String) -> Unit = { _, _ -> }

    val sessionTokens = mutableListOf<String>()

    override suspend fun uploadSavedPicture(
        familyId: String, choreId: String, filePath: String, sessionToken: String
    ): EmptyResult<DataError> {
        sessionTokens += sessionToken
        calls += "UPLOAD $choreId $filePath"
        return answer
    }

    override suspend fun sendPreset(
        familyId: String, choreId: String, iconName: String, sessionToken: String
    ): EmptyResult<DataError> {
        calls += "PRESET $choreId $iconName"
        if (answer is Result.Success) onPreset(choreId, iconName)
        return answer
    }
}
