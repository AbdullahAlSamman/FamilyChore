package org.aals.family.chore.domain.repository

import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus

/** Rewards of the families and the children's requests. Every change is audited with its actor. */
interface RewardRepository {
    /** Rewards that are not removed, oldest first. */
    suspend fun getRewards(familyId: String): List<Reward>

    /** Newest first; only those of [userId] if given. */
    suspend fun getRequests(familyId: String, userId: String? = null): List<RewardRequest>

    suspend fun addReward(reward: Reward, actorId: String): AddRewardResult

    /** Changes the reward only if it still is as [seen]; a repeated change counts as done. */
    suspend fun updateReward(familyId: String, rewardId: String, new: RewardValues, seen: RewardValues, actorId: String): UpdateRewardResult

    /** False if the family has no such reward. Open requests stay. */
    suspend fun removeReward(familyId: String, rewardId: String, actorId: String): Boolean

    /** The child [userId] asks for a reward; its current title, price and icon are copied into the request. */
    suspend fun askForReward(ask: RewardAsk): AskForRewardResult

    /**
     * Approves, declines or cancels an open request. An approval checks the balance and writes the ledger entry in
     * the same DB transaction. With [ownerId] only that child's request is found.
     */
    suspend fun closeRequest(
        familyId: String,
        requestId: String,
        status: RewardRequestStatus,
        actorId: String,
        now: Long,
        ownerId: String? = null
    ): CloseRequestResult
}

/** What a parent can edit. */
data class RewardValues(val title: String, val description: String, val pointCost: Int, val iconName: String?)

data class RewardAsk(
    val id: String,
    val familyId: String,
    val rewardId: String,
    val userId: String,
    val seenPointCost: Int,
    val now: Long
)

sealed interface AddRewardResult {
    data class Created(val reward: Reward) : AddRewardResult

    /** The same id is already in this family (a retry): nothing changed. */
    data class AlreadyAdded(val reward: Reward) : AddRewardResult

    /** The family removed this reward, e.g. before a retry arrived: nothing changed. */
    data object Removed : AddRewardResult

    /** The id belongs to another family's reward: nothing changed. */
    data object IdInUse : AddRewardResult
}

sealed interface UpdateRewardResult {
    /** Also for a retry, when the values were already saved. */
    data class Updated(val reward: Reward) : UpdateRewardResult

    /** Another parent changed the reward first: nothing changed. */
    data object ChangedMeanwhile : UpdateRewardResult

    data object NotFound : UpdateRewardResult
}

sealed interface AskForRewardResult {
    data class Created(val request: RewardRequest) : AskForRewardResult

    /** The same child already asked with this id (a retry): nothing changed. */
    data class AlreadyAsked(val request: RewardRequest) : AskForRewardResult

    data object NoSuchReward : AskForRewardResult

    /** The reward no longer costs what the child saw. */
    data object PriceChanged : AskForRewardResult

    /** The points not reserved by other open requests are too few. */
    data object NotEnoughPoints : AskForRewardResult

    /** The id belongs to another request or a ledger entry, so an approval could not take the points. */
    data object IdInUse : AskForRewardResult
}

sealed interface CloseRequestResult {
    data class Closed(val request: RewardRequest) : CloseRequestResult

    /** It already has this status (a retry, or two parents at once): nothing changed. */
    data class AlreadyClosed(val request: RewardRequest) : CloseRequestResult

    data object NotFound : CloseRequestResult

    /** It was closed with another status before. */
    data object DecidedOtherwise : CloseRequestResult

    /** The request stays open: the parent can approve later or decline. */
    data object NotEnoughPoints : CloseRequestResult

    /** The ledger already has an entry with the request's id: nothing changed. */
    data object EntryIdInUse : CloseRequestResult
}
