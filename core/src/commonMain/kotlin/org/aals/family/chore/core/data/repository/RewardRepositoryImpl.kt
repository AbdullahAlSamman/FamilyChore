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
import org.aals.family.chore.core.data.local.dao.LocalRequestResult
import org.aals.family.chore.core.data.local.dao.RewardDao
import org.aals.family.chore.core.data.mapper.toEntity
import org.aals.family.chore.core.data.mapper.toReward
import org.aals.family.chore.core.data.mapper.toRewardRequest
import org.aals.family.chore.core.data.mapper.toValuesDto
import org.aals.family.chore.core.data.remote.RewardDataSource
import org.aals.family.chore.core.data.remote.dto.AskForRewardRequest
import org.aals.family.chore.core.data.remote.dto.CloseRewardRequest
import org.aals.family.chore.core.data.remote.dto.CreateRewardRequest
import org.aals.family.chore.core.data.remote.dto.RewardDto
import org.aals.family.chore.core.data.remote.dto.RewardValuesDto
import org.aals.family.chore.core.data.remote.dto.UpdateRewardRequest
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.usecase.redemptionTransaction
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider

class RewardRepositoryImpl(
    private val rewardDao: RewardDao,
    private val rewardDataSource: RewardDataSource,
    private val tokenStorage: TokenStorage,
    private val timeProvider: TimeProvider,
    private val logger: Logger
) : RewardRepository {

    /** Keeps a pull that started before a change from writing the old state after it. */
    private val mutex = Mutex()

    /** Values sent by reward id for creates without a saved answer; guarded by [mutex]. */
    private val sentCreates = mutableMapOf<String, Set<RewardValuesDto>>()

    /** By family id. */
    private val pulls = MutableStateFlow<Map<String, ListStatus>>(emptyMap())

    override fun getRewards(familyId: String): Flow<List<Reward>> =
        rewardDao.getRewards(familyId).map { entities -> entities.map { it.toReward() } }

    override fun getRequestsForFamily(familyId: String): Flow<List<RewardRequest>> =
        rewardDao.getRequestsForFamily(familyId).map { entities -> entities.map { it.toRewardRequest() } }

    override fun getRequestsForUser(familyId: String, userId: String): Flow<List<RewardRequest>> =
        rewardDao.getRequestsForUser(familyId, userId).map { entities -> entities.map { it.toRewardRequest() } }

    override fun getListStatus(familyId: String): Flow<ListStatus> = flow {
        if (isOffline()) {
            emit(ListStatus.LOADED)
        } else {
            emitAll(pulls.map { it[familyId] ?: ListStatus.NOT_LOADED }.distinctUntilChanged())
        }
    }

    override suspend fun syncRewards(familyId: String): EmptyResult<DataError> = mutex.withLock {
        if (isOffline()) return@withLock Result.Success(Unit)
        val result = pull(familyId)
        pulls.update {
            val isKnown = result is Result.Success || it[familyId] == ListStatus.LOADED
            it + (familyId to if (isKnown) ListStatus.LOADED else ListStatus.FAILED)
        }
        result
    }

    private suspend fun pull(familyId: String): EmptyResult<DataError> = saving("Reward sync of family $familyId", DataError.Local.UNKNOWN) {
        when (val result = rewardDataSource.getRewards(familyId)) {
            is Result.Error -> result
            is Result.Success -> {
                rewardDao.savePull(
                    familyId = familyId,
                    rewards = result.data.rewards.map { it.toReward().toEntity() },
                    requests = result.data.requests.map { it.toRewardRequest().toEntity() }
                )
                Result.Success(Unit)
            }
        }
    }

    override suspend fun addReward(reward: Reward): EmptyResult<DataError> = mutex.withLock {
        val saved = if (isOffline()) {
            reward
        } else {
            when (val result = createOnServer(reward)) {
                is Result.Error -> return@withLock result
                is Result.Success -> result.data.toReward()
            }
        }
        saving("Saving reward ${reward.id}", DataError.Local.UNKNOWN) {
            rewardDao.upsertRewards(listOf(saved.toEntity()))
            logger.i { "Added reward ${reward.id} (${reward.pointCost} points) to family ${reward.familyId}" }
            Result.Success(Unit)
        }
    }

    override suspend fun updateReward(reward: Reward, seen: Reward): EmptyResult<DataError> = mutex.withLock {
        if (!isOffline()) {
            val request = UpdateRewardRequest(reward.toValuesDto(), seen = seen.toValuesDto())
            val result = rewardDataSource.updateReward(reward.familyId, reward.id, request)
            if (result is Result.Error) return@withLock result
        }
        saving("Saving reward ${reward.id}", DataError.Local.UNKNOWN) {
            val rows = rewardDao.updateReward(
                reward.id, reward.familyId, reward.title, reward.description, reward.pointCost, reward.iconName
            )
            if (rows == 0) return@saving Result.Error(DataError.Local.NOT_FOUND)
            logger.i { "Changed reward ${reward.id} of family ${reward.familyId} (${reward.pointCost} points)" }
            Result.Success(Unit)
        }
    }

    override suspend fun removeReward(familyId: String, rewardId: String): EmptyResult<DataError> = mutex.withLock {
        if (!isOffline()) {
            val result = rewardDataSource.removeReward(familyId, rewardId)
            // Not found: another parent removed it first.
            if (result is Result.Error && result.error != DataError.Network.NOT_FOUND) return@withLock result
        }
        saving("Removing reward $rewardId", DataError.Local.UNKNOWN) {
            rewardDao.removeReward(rewardId, familyId)
            logger.i { "Removed reward $rewardId of family $familyId" }
            Result.Success(Unit)
        }
    }

    override suspend fun requestReward(requestId: String, reward: Reward, userId: String): EmptyResult<RewardRequestError> = mutex.withLock {
        val what = "Request $requestId of $userId for reward ${reward.id} (${reward.pointCost} points)"
        saving(what, RewardRequestError.FAILED) {
            if (isOffline()) {
                val request = RewardRequest(
                    id = requestId,
                    familyId = reward.familyId,
                    rewardId = reward.id,
                    userId = userId,
                    rewardTitle = reward.title,
                    pointCost = reward.pointCost,
                    iconName = reward.iconName,
                    createdAt = timeProvider.now()
                )
                return@saving rewardDao.addRequest(request.toEntity()).toResult(what)
            }
            val ask = AskForRewardRequest(requestId, reward.id, seenPointCost = reward.pointCost)
            when (val result = rewardDataSource.askForReward(reward.familyId, ask)) {
                is Result.Error -> refused(
                    what, result.error,
                    // Gone or at another price.
                    ifConflict = RewardRequestError.REWARD_CHANGED, ifNotFound = RewardRequestError.REWARD_CHANGED
                )
                is Result.Success -> {
                    rewardDao.upsertRequests(listOf(result.data.toRewardRequest().toEntity()))
                    logger.i { "$what: saved" }
                    Result.Success(Unit)
                }
            }
        }
    }

    override suspend fun cancelRequest(request: RewardRequest): EmptyResult<RewardRequestError> =
        close(request, RewardRequestStatus.CANCELLED, request.userId)

    override suspend fun approveRequest(request: RewardRequest, parentId: String): EmptyResult<RewardRequestError> =
        close(request, RewardRequestStatus.APPROVED, parentId)

    override suspend fun declineRequest(request: RewardRequest, parentId: String): EmptyResult<RewardRequestError> =
        close(request, RewardRequestStatus.DECLINED, parentId)

    private suspend fun close(request: RewardRequest, status: RewardRequestStatus, actorId: String): EmptyResult<RewardRequestError> =
        mutex.withLock {
            val what = "Request ${request.id} (${request.pointCost} points) to $status by $actorId"
            saving(what, RewardRequestError.FAILED) {
                if (isOffline()) {
                    val closed = request.copy(status = status, decidedBy = actorId, decidedAt = timeProvider.now())
                    return@saving rewardDao.closeRequest(closed.toEntity(), closed.ledgerEntry()?.toEntity()).toResult(what)
                }
                when (val result = rewardDataSource.closeRequest(request.familyId, request.id, CloseRewardRequest(status))) {
                    is Result.Error -> refused(
                        what, result.error,
                        ifConflict = RewardRequestError.ALREADY_DECIDED, ifNotFound = RewardRequestError.FAILED
                    )
                    is Result.Success -> {
                        val closed = result.data.toRewardRequest()
                        val entry = closed.ledgerEntry()
                        // The same entry the server wrote, so the points show at once; the next pull replaces it by id.
                        if (entry != null) rewardDao.saveApproval(closed.toEntity(), entry.toEntity())
                        else rewardDao.upsertRequests(listOf(closed.toEntity()))
                        logger.i { "$what: saved" }
                        Result.Success(Unit)
                    }
                }
            }
        }

    /** Null unless approved. */
    private fun RewardRequest.ledgerEntry() =
        if (status == RewardRequestStatus.APPROVED) redemptionTransaction(this, checkNotNull(decidedBy), checkNotNull(decidedAt)) else null

    private fun refused(
        what: String,
        error: DataError.Network,
        ifConflict: RewardRequestError,
        ifNotFound: RewardRequestError
    ): Result.Error<RewardRequestError> {
        logger.w { "$what refused: $error" }
        return Result.Error(
            when (error) {
                DataError.Network.NOT_ENOUGH_POINTS -> RewardRequestError.NOT_ENOUGH_POINTS
                DataError.Network.CONFLICT -> ifConflict
                DataError.Network.NOT_FOUND -> ifNotFound
                else -> RewardRequestError.FAILED
            }
        )
    }

    private fun LocalRequestResult.toResult(what: String): EmptyResult<RewardRequestError> {
        logger.i { "$what: $this" }
        return when (this) {
            LocalRequestResult.DONE -> Result.Success(Unit)
            LocalRequestResult.REWARD_CHANGED -> Result.Error(RewardRequestError.REWARD_CHANGED)
            LocalRequestResult.NOT_ENOUGH_POINTS -> Result.Error(RewardRequestError.NOT_ENOUGH_POINTS)
            LocalRequestResult.ALREADY_DECIDED -> Result.Error(RewardRequestError.ALREADY_DECIDED)
        }
    }

    /** After a lost response, only values this device sent are replaced; others are another parent's edit. */
    private suspend fun createOnServer(reward: Reward): Result<RewardDto, DataError.Network> {
        val values = reward.toValuesDto()
        val sent = sentCreates[reward.id].orEmpty() + values
        // Before sending: the answer may never come.
        sentCreates[reward.id] = sent
        val created = rewardDataSource.createReward(reward.familyId, CreateRewardRequest(reward.id, values))
        val stored = (created as? Result.Success)?.data?.toReward()?.toValuesDto() ?: return created
        val result = when (stored) {
            values -> created
            in sent -> rewardDataSource.updateReward(reward.familyId, reward.id, UpdateRewardRequest(values, seen = stored))
            else -> {
                logger.w { "Reward ${reward.id} was changed by another parent since it was sent; not overwritten" }
                Result.Error(DataError.Network.CONFLICT)
            }
        }
        if (result is Result.Success) sentCreates -= reward.id
        return result
    }

    /** Returns [onThrow] instead of throwing: a failed write must not end the live updates or crash the screen. */
    private suspend fun <E : org.aals.family.chore.core.domain.util.Error> saving(
        what: String,
        onThrow: E,
        block: suspend () -> EmptyResult<E>
    ): EmptyResult<E> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.e(e) { "$what failed" }
        Result.Error(onThrow)
    }

    private suspend fun isOffline() = tokenStorage.getOfflineMode() == true
}
