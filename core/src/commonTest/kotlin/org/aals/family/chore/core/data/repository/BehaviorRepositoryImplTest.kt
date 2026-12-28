package org.aals.family.chore.core.data.repository

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.local.dao.BehaviorDao
import org.aals.family.chore.core.data.local.entity.BehaviorEntity
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.remote.BehaviorDataSource
import org.aals.family.chore.core.data.remote.dto.BehaviorDto
import org.aals.family.chore.core.data.remote.dto.CreateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.UpdateBehaviorRequest
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.Test

class BehaviorRepositoryImplTest {

    private val dao = FakeBehaviorDao()
    private val server = FakeBehaviorDataSource()
    private val tokenStorage = FakeTokenStorage()
    private val repository = BehaviorRepositoryImpl(dao, server, tokenStorage, Logger.withTag("Test"))

    private val sharing = BehaviorItem("b1", "f1", "Sharing", 5, 1L)

    private suspend fun saved() = repository.getBehaviors("f1").first()

    @Test
    fun `a pull makes the saved list the server's`() = runTest {
        dao.upsertBehaviors(listOf(BehaviorEntity("gone", "f1", "Gone", 1, 1L), BehaviorEntity("other", "f2", "Other", 1, 1L)))
        server.behaviors["b1"] = sharing.toDto()

        assertThat(repository.syncBehaviors("f1")).isEqualTo(Result.Success(Unit))

        assertThat(saved()).containsExactly(sharing)
        assertThat(repository.getBehaviors("f2").first().size).isEqualTo(1)
    }

    @Test
    fun `changes reach the server and then this device`() = runTest {
        repository.addBehavior(sharing)
        assertThat(saved()).containsExactly(sharing)

        repository.updateBehavior(sharing.copy(name = "Sharing toys", points = 8), sharing)
        assertThat(saved().single().name).isEqualTo("Sharing toys")
        assertThat(server.behaviors.getValue("b1").points).isEqualTo(8)

        repository.removeBehavior("f1", "b1")
        assertThat(saved()).isEmpty()
        assertThat(server.behaviors.size).isEqualTo(0)
    }

    @Test
    fun `a failed change leaves this device as it was`() = runTest {
        repository.addBehavior(sharing)
        server.error = DataError.Network.NO_INTERNET

        assertThat(repository.addBehavior(sharing.copy(id = "b2"))).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
        assertThat(repository.updateBehavior(sharing.copy(points = 9), sharing)).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
        assertThat(repository.removeBehavior("f1", "b1")).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))
        assertThat(repository.syncBehaviors("f1")).isEqualTo(Result.Error(DataError.Network.NO_INTERNET))

        assertThat(saved()).containsExactly(sharing)
    }

    @Test
    fun `a create repeated with new values after a lost response keeps the new values`() = runTest {
        loseAnswer { repository.addBehavior(sharing) }

        assertThat(repository.addBehavior(sharing.copy(name = "Sharing toys", points = 8))).isEqualTo(Result.Success(Unit))

        assertThat(saved().single().name).isEqualTo("Sharing toys")
        assertThat(server.behaviors.getValue("b1").points).isEqualTo(8)
    }

    /** The server stores what [send] sends, but this device never hears back. */
    private suspend fun loseAnswer(send: suspend () -> Result<Unit, DataError>) {
        server.losesAnswers = true
        assertThat(send()).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))
        server.losesAnswers = false
    }

    @Test
    fun `a create repeated after a lost response does not undo another parent's edit`() = runTest {
        loseAnswer { repository.addBehavior(sharing) }
        val changed = sharing.copy(points = 9).toDto()
        server.behaviors["b1"] = changed

        // Also with the values of the first try, and again: only the form decides to overwrite.
        for (again in listOf(sharing, sharing.copy(points = 7), sharing)) {
            assertThat(repository.addBehavior(again)).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        }

        assertThat(server.behaviors.getValue("b1")).isEqualTo(changed)
        assertThat(saved()).isEmpty()
    }

    @Test
    fun `values of any earlier try are this parent's own and no conflict`() = runTest {
        // The first try never arrives, the answers of the next two are lost.
        server.error = DataError.Network.NO_INTERNET
        repository.addBehavior(sharing)
        server.error = null
        loseAnswer { repository.addBehavior(sharing.copy(points = 6)) }
        server.losesUpdateAnswers = true
        assertThat(repository.addBehavior(sharing.copy(points = 7))).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))
        server.losesUpdateAnswers = false
        assertThat(server.behaviors.getValue("b1").points).isEqualTo(7)

        val last = sharing.copy(points = 8)
        assertThat(repository.addBehavior(last)).isEqualTo(Result.Success(Unit))

        assertThat(server.behaviors.getValue("b1").points).isEqualTo(8)
        assertThat(saved()).containsExactly(last)
    }

    @Test
    fun `an edit of outdated values is refused and changes nothing`() = runTest {
        repository.addBehavior(sharing)
        server.behaviors["b1"] = sharing.copy(name = "Sharing toys").toDto()

        assertThat(repository.updateBehavior(sharing.copy(points = 8), sharing)).isEqualTo(Result.Error(DataError.Network.CONFLICT))

        assertThat(saved()).containsExactly(sharing)
        assertThat(server.behaviors.getValue("b1").name).isEqualTo("Sharing toys")
    }

    @Test
    fun `the list counts as loaded from the first pull that worked`() = runTest {
        suspend fun status() = repository.getListStatus("f1").first()
        assertThat(status()).isEqualTo(ListStatus.NOT_LOADED)

        server.error = DataError.Network.SERVER_ERROR
        repository.syncBehaviors("f1")
        assertThat(status()).isEqualTo(ListStatus.FAILED)

        server.error = null
        repository.syncBehaviors("f1")
        assertThat(status()).isEqualTo(ListStatus.LOADED)

        server.error = DataError.Network.SERVER_ERROR
        repository.syncBehaviors("f1")
        assertThat(status()).isEqualTo(ListStatus.LOADED)
        assertThat(repository.getListStatus("f2").first()).isEqualTo(ListStatus.NOT_LOADED)
    }

    @Test
    fun `a failed local write is returned as an error`() = runTest {
        dao.writeError = IllegalStateException("disk")

        assertThat(repository.syncBehaviors("f1")).isEqualTo(Result.Error(DataError.Local.UNKNOWN))
    }

    @Test
    fun `removing what another parent already removed succeeds`() = runTest {
        repository.addBehavior(sharing)
        server.behaviors.clear()

        assertThat(repository.removeBehavior("f1", "b1")).isEqualTo(Result.Success(Unit))
        assertThat(saved()).isEmpty()
    }

    @Test
    fun `single-device mode never calls the server`() = runTest {
        tokenStorage.setOfflineMode(true)
        server.error = DataError.Network.NO_INTERNET

        repository.addBehavior(sharing)
        assertThat(repository.syncBehaviors("f1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.getListStatus("f1").first()).isEqualTo(ListStatus.LOADED)
        assertThat(repository.updateBehavior(sharing.copy(points = 9), sharing)).isEqualTo(Result.Success(Unit))
        assertThat(saved().single().points).isEqualTo(9)
        assertThat(repository.removeBehavior("f1", "b1")).isEqualTo(Result.Success(Unit))
        assertThat(saved()).isEmpty()
        assertThat(repository.updateBehavior(sharing, sharing)).isEqualTo(Result.Error(DataError.Local.NOT_FOUND))
    }
}

internal class FakeBehaviorDao : BehaviorDao {
    val rows = MutableStateFlow<Map<String, BehaviorEntity>>(emptyMap())

    override fun getBehaviors(familyId: String): Flow<List<BehaviorEntity>> = rows.map { rows ->
        rows.values.filter { it.familyId == familyId && !it.isRemoved }.sortedBy { it.createdAt }
    }
    override suspend fun upsertBehaviors(behaviors: List<BehaviorEntity>) {
        rows.value += behaviors.associateBy { it.id }
    }
    override suspend fun updateBehavior(id: String, familyId: String, name: String, points: Int): Int {
        val row = rows.value[id]?.takeIf { it.familyId == familyId && !it.isRemoved } ?: return 0
        rows.value += id to row.copy(name = name, points = points)
        return 1
    }
    override suspend fun removeBehavior(id: String, familyId: String) {
        rows.value[id]?.takeIf { it.familyId == familyId }?.let { rows.value += id to it.copy(isRemoved = true) }
    }
    var writeError: Exception? = null
    override suspend fun deleteFamilyBehaviors(familyId: String) {
        writeError?.let { throw it }
        rows.value = rows.value.filterValues { it.familyId != familyId }
    }
}

private class FakeBehaviorDataSource : BehaviorDataSource(HttpClient(MockEngine { respondOk() })) {
    val behaviors = linkedMapOf<String, BehaviorDto>()
    var error: DataError.Network? = null
    /** Creates or updates are stored, but the answer never arrives. */
    var losesAnswers = false
    var losesUpdateAnswers = false

    override suspend fun getBehaviors(familyId: String): Result<List<BehaviorDto>, DataError.Network> =
        error?.let { Result.Error(it) } ?: Result.Success(behaviors.values.toList())

    override suspend fun createBehavior(familyId: String, request: CreateBehaviorRequest): Result<BehaviorDto, DataError.Network> {
        error?.let { return Result.Error(it) }
        val stored = behaviors.getOrPut(request.id) { BehaviorDto(request.id, familyId, request.name, request.points, 1L) }
        return if (losesAnswers) Result.Error(DataError.Network.REQUEST_TIMEOUT) else Result.Success(stored)
    }

    override suspend fun updateBehavior(familyId: String, behaviorId: String, request: UpdateBehaviorRequest): Result<BehaviorDto, DataError.Network> {
        error?.let { return Result.Error(it) }
        val old = behaviors[behaviorId] ?: return Result.Error(DataError.Network.NOT_FOUND)
        if (old.name != request.seenName || old.points != request.seenPoints) return Result.Error(DataError.Network.CONFLICT)
        val stored = old.copy(name = request.name, points = request.points).also { behaviors[behaviorId] = it }
        return if (losesUpdateAnswers) Result.Error(DataError.Network.REQUEST_TIMEOUT) else Result.Success(stored)
    }

    override suspend fun removeBehavior(familyId: String, behaviorId: String): Result<Unit, DataError.Network> {
        error?.let { return Result.Error(it) }
        return if (behaviors.remove(behaviorId) == null) Result.Error(DataError.Network.NOT_FOUND) else Result.Success(Unit)
    }
}
