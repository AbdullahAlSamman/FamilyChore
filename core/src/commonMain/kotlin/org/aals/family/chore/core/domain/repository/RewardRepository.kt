package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Error

/** The family's rewards and the children's requests. Changes go to the server first and are never queued. */
interface RewardRepository {
    /** Rewards that are not removed, oldest first. */
    fun getRewards(familyId: String): Flow<List<Reward>>

    /** Newest first. */
    fun getRequestsForFamily(familyId: String): Flow<List<RewardRequest>>

    /** Newest first; for a child, who may see only their own. */
    fun getRequestsForUser(familyId: String, userId: String): Flow<List<RewardRequest>>

    /** Tells an empty list of rewards from one that was never pulled. */
    fun getListStatus(familyId: String): Flow<ListStatus>

    /** Pulls the rewards and the requests the signed-in user may see; does nothing in single-device mode. */
    suspend fun syncRewards(familyId: String): EmptyResult<DataError>

    /** Safe to repeat with the same id after a lost response. */
    suspend fun addReward(reward: Reward): EmptyResult<DataError>

    /** [seen] is the reward as the parent opened it; `CONFLICT` if another parent changed it since. */
    suspend fun updateReward(reward: Reward, seen: Reward): EmptyResult<DataError>

    /** Hides the reward; requests and ledger entries keep their copy of it. */
    suspend fun removeReward(familyId: String, rewardId: String): EmptyResult<DataError>

    /** A child asks for [reward] at the price they see. Safe to repeat with the same [requestId]. */
    suspend fun requestReward(requestId: String, reward: Reward, userId: String): EmptyResult<RewardRequestError>

    /** The child takes their own open request back. */
    suspend fun cancelRequest(request: RewardRequest): EmptyResult<RewardRequestError>

    /** Takes the points and closes the request, both or neither. */
    suspend fun approveRequest(request: RewardRequest, parentId: String): EmptyResult<RewardRequestError>

    suspend fun declineRequest(request: RewardRequest, parentId: String): EmptyResult<RewardRequestError>
}

/** Why a request was not made or decided. */
enum class RewardRequestError : Error {
    NOT_ENOUGH_POINTS,

    /** The reward was edited or removed since it was shown. */
    REWARD_CHANGED,

    /** Someone else decided or cancelled first. */
    ALREADY_DECIDED,

    /** No connection or any other failure. */
    FAILED
}
