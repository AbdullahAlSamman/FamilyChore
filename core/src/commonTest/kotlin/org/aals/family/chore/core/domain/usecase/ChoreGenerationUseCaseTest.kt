package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNotEmpty
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.AppPreferencesRepositoryImpl
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.validation.IdValidator
import kotlin.test.Test

class ChoreGenerationUseCaseTest {

    private val now = 1_766_000_000_000L // 2025-12-17, a 13-digit epoch millis like every real timestamp

    private fun template(id: String) = Chore(
        id = id, familyId = "family1", name = "Dishes", description = null, points = 10,
        status = ChoreStatus.PENDING, assignedTo = "child1", createdBy = "parent1",
        createdAt = now, updatedAt = now, recurrence = Recurrence.DAILY
    )

    @Test
    fun `instances of a UUID template have ids that fit the server id column`() = runTest {
        val repository = RecordingChoreRepository(listOf(template(randomUUID())))

        ChoreGenerationUseCase(repository, preferences(offline = true), object : TimeProvider { override fun now() = now })("family1")

        assertThat(repository.created).isNotEmpty()
        repository.created.forEach { instance ->
            assertThat(instance.id.length).isLessThanOrEqualTo(IdValidator.MAX_LENGTH)
            assertThat(IdValidator.validate(instance.id)).isEqualTo(null)
        }
    }

    @Test
    fun `instance ids are deterministic so devices generating the same day agree`() = runTest {
        val templateId = randomUUID()
        val first = RecordingChoreRepository(listOf(template(templateId)))
        val second = RecordingChoreRepository(listOf(template(templateId)))
        val clock = object : TimeProvider { override fun now() = now }

        ChoreGenerationUseCase(first, preferences(offline = true), clock)("family1")
        ChoreGenerationUseCase(second, preferences(offline = true), clock)("family1")

        assertThat(first.created.map { it.id }).isEqualTo(second.created.map { it.id })
    }

    @Test
    fun `with a server or before a mode is chosen nothing is generated or rejected`() = runTest {
        val missed = template("t1").copy(id = "old", parentChoreId = "t1", dueDate = 1L)

        listOf(false, null).forEach { offline ->
            val repository = RecordingChoreRepository(listOf(template("t1"), missed))

            ChoreGenerationUseCase(repository, preferences(offline), object : TimeProvider { override fun now() = now })("family1")

            assertThat(repository.created).isEmpty()
            assertThat(repository.getChoresForFamily("family1").first().last().status).isEqualTo(ChoreStatus.PENDING)
        }
    }

    @Test
    fun `overdue open instances are rejected and one waiting for approval is not`() = runTest {
        fun overdue(id: String, status: ChoreStatus) =
            template("t1").copy(id = id, parentChoreId = "t1", dueDate = 1L, status = status)
        val repository = RecordingChoreRepository(
            listOf(overdue("open", ChoreStatus.PENDING), overdue("waiting", ChoreStatus.PENDING_APPROVAL))
        )

        ChoreGenerationUseCase(repository, preferences(offline = true), object : TimeProvider { override fun now() = now })("family1")

        val statuses = repository.getChoresForFamily("family1").first().associate { it.id to it.status }
        assertThat(statuses["open"]).isEqualTo(ChoreStatus.REJECTED)
        assertThat(statuses["waiting"]).isEqualTo(ChoreStatus.PENDING_APPROVAL)
    }

    private suspend fun preferences(offline: Boolean?) =
        AppPreferencesRepositoryImpl(FakeTokenStorage().apply { setOfflineMode(offline) })
}

/** Serves [initial] chores and records every chore the use case creates. */
private class RecordingChoreRepository(initial: List<Chore>) : ChoreRepository {
    private val chores = MutableStateFlow(initial)
    val created = mutableListOf<Chore>()
    override val refusedChanges: Flow<org.aals.family.chore.core.domain.model.RefusedChange> = kotlinx.coroutines.flow.emptyFlow()

    override fun getChoresForFamily(familyId: String): Flow<List<Chore>> = chores
    override fun getChoresForUser(userId: String): Flow<List<Chore>> =
        chores.map { list -> list.filter { it.assignedTo == userId } }

    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        created += chore
        chores.value = chores.value + chore
        return Result.Success(Unit)
    }

    override suspend fun updateChoreStatus(
        familyId: String, choreId: String, newStatus: ChoreStatus, adminId: String?
    ): Result<Unit, DataError> {
        chores.value = chores.value.map { if (it.id == choreId) it.copy(status = newStatus) else it }
        return Result.Success(Unit)
    }

    override suspend fun uploadPhotoProof(familyId: String, choreId: String, fileName: String, photoBytes: ByteArray): Result<String, DataError> =
        Result.Error(DataError.Network.UNKNOWN)
    override suspend fun downloadPhotoProof(familyId: String, choreId: String, proofFileId: String): Result<ByteArray, DataError> =
        Result.Error(DataError.Network.UNKNOWN)
    override suspend fun syncChores(familyId: String): Result<Unit, DataError> = Result.Success(Unit)
    override fun observeRemoteChanges(familyId: String): Flow<Unit> = emptyFlow()
    override suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun downloadChoreImage(familyId: String, choreId: String): EmptyResult<DataError> = Result.Success(Unit)
    override suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError> = Result.Error(DataError.Network.UNKNOWN)
    override suspend fun clearTempChoreImage(filePath: String) = Unit
    override suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> = Result.Success(Unit)
}
