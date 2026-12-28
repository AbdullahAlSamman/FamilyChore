package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aals.family.chore.core.data.local.dao.BehaviorDao
import org.aals.family.chore.core.data.mapper.toBehaviorItem
import org.aals.family.chore.core.data.mapper.toEntity
import org.aals.family.chore.core.data.remote.BehaviorDataSource
import org.aals.family.chore.core.data.remote.dto.BehaviorDto
import org.aals.family.chore.core.data.remote.dto.CreateBehaviorRequest
import org.aals.family.chore.core.data.remote.dto.UpdateBehaviorRequest
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

class BehaviorRepositoryImpl(
    private val behaviorDao: BehaviorDao,
    private val behaviorDataSource: BehaviorDataSource,
    private val tokenStorage: TokenStorage,
    private val logger: Logger
) : BehaviorRepository {

    /** Keeps a pull that started before a change from writing the old list after it. */
    private val mutex = Mutex()

    /** Creates sent without a saved answer, by behavior id; guarded by [mutex]. */
    private val sentCreates = mutableMapOf<String, Set<CreateBehaviorRequest>>()

    /** By family id. */
    private val pulls = MutableStateFlow<Map<String, ListStatus>>(emptyMap())

    override fun getBehaviors(familyId: String): Flow<List<BehaviorItem>> =
        behaviorDao.getBehaviors(familyId).map { entities -> entities.map { it.toBehaviorItem() } }

    override fun getListStatus(familyId: String): Flow<ListStatus> = flow {
        if (isOffline()) {
            emit(ListStatus.LOADED)
        } else {
            emitAll(pulls.map { it[familyId] ?: ListStatus.NOT_LOADED }.distinctUntilChanged())
        }
    }

    override suspend fun syncBehaviors(familyId: String): Result<Unit, DataError> = mutex.withLock {
        if (isOffline()) return@withLock Result.Success(Unit)
        val result = pull(familyId)
        pulls.update {
            val isKnown = result is Result.Success || it[familyId] == ListStatus.LOADED
            it + (familyId to if (isKnown) ListStatus.LOADED else ListStatus.FAILED)
        }
        result
    }

    private suspend fun pull(familyId: String): Result<Unit, DataError> = try {
        when (val result = behaviorDataSource.getBehaviors(familyId)) {
            is Result.Error -> result
            is Result.Success -> {
                behaviorDao.replaceFamilyBehaviors(familyId, result.data.map { it.toEntity() })
                Result.Success(Unit)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Returned, not thrown: a failed write must not end the live updates that call this.
        logger.e(e) { "Behavior sync of family $familyId failed" }
        Result.Error(DataError.Local.UNKNOWN)
    }

    override suspend fun addBehavior(item: BehaviorItem): Result<Unit, DataError> = mutex.withLock {
        val saved = if (isOffline()) {
            item.toEntity()
        } else {
            when (val result = createOnServer(item)) {
                is Result.Error -> return@withLock result
                is Result.Success -> result.data.toEntity()
            }
        }
        behaviorDao.upsertBehaviors(listOf(saved))
        logger.i { "Added behavior ${item.id} (${item.points} points) to family ${item.familyId}" }
        Result.Success(Unit)
    }

    override suspend fun updateBehavior(item: BehaviorItem, seen: BehaviorItem): Result<Unit, DataError> = mutex.withLock {
        if (!isOffline()) {
            val request = UpdateBehaviorRequest(item.name, item.points, seenName = seen.name, seenPoints = seen.points)
            val result = behaviorDataSource.updateBehavior(item.familyId, item.id, request)
            if (result is Result.Error) return@withLock result
        }
        if (behaviorDao.updateBehavior(item.id, item.familyId, item.name, item.points) == 0) {
            return@withLock Result.Error(DataError.Local.NOT_FOUND)
        }
        logger.i { "Changed behavior ${item.id} of family ${item.familyId} (${item.points} points)" }
        Result.Success(Unit)
    }

    override suspend fun removeBehavior(familyId: String, behaviorId: String): Result<Unit, DataError> = mutex.withLock {
        if (!isOffline()) {
            val result = behaviorDataSource.removeBehavior(familyId, behaviorId)
            // Not found: another parent removed it first.
            if (result is Result.Error && result.error != DataError.Network.NOT_FOUND) return@withLock result
        }
        behaviorDao.removeBehavior(behaviorId, familyId)
        logger.i { "Removed behavior $behaviorId of family $familyId" }
        Result.Success(Unit)
    }

    /** After a lost response, only values this device sent are replaced; others are another parent's edit. */
    private suspend fun createOnServer(item: BehaviorItem): Result<BehaviorDto, DataError.Network> {
        val request = CreateBehaviorRequest(item.id, item.name, item.points)
        val sent = sentCreates[item.id].orEmpty() + request
        // Before sending: the answer may never come.
        sentCreates[item.id] = sent
        val created = behaviorDataSource.createBehavior(item.familyId, request)
        val stored = (created as? Result.Success)?.data ?: return created
        val result = when (request.copy(name = stored.name, points = stored.points)) {
            request -> created
            in sent -> behaviorDataSource.updateBehavior(
                item.familyId, item.id, UpdateBehaviorRequest(item.name, item.points, seenName = stored.name, seenPoints = stored.points)
            )
            else -> {
                logger.w { "Behavior ${item.id} was changed by another parent since it was sent; not overwritten" }
                Result.Error(DataError.Network.CONFLICT)
            }
        }
        if (result is Result.Success) sentCreates -= item.id
        return result
    }

    private suspend fun isOffline() = tokenStorage.getOfflineMode() == true
}
