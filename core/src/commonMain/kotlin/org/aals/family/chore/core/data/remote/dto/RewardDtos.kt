package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable
import org.aals.family.chore.core.domain.model.RewardRequestStatus

@Serializable
data class RewardDto(
    val id: String,
    val familyId: String,
    val title: String,
    val description: String,
    val pointCost: Int,
    val iconName: String? = null,
    val createdAt: Long
)

@Serializable
data class RewardRequestDto(
    val id: String,
    val familyId: String,
    val rewardId: String,
    val userId: String,
    val rewardTitle: String,
    val pointCost: Int,
    val iconName: String? = null,
    val status: RewardRequestStatus,
    val createdAt: Long,
    val decidedBy: String? = null,
    val decidedAt: Long? = null
)

/** [requests] holds all of the family for a parent, only the caller's own for a child. */
@Serializable
data class RewardsResponse(
    val rewards: List<RewardDto>,
    val requests: List<RewardRequestDto>
)

/** What a parent can edit. */
@Serializable
data class RewardValuesDto(
    val title: String,
    val description: String,
    val pointCost: Int,
    val iconName: String? = null
)

/** [id] comes from the app, so a repeated create adds nothing. */
@Serializable
data class CreateRewardRequest(
    val id: String,
    val values: RewardValuesDto
)

/** Refused with 409 if the reward no longer has the [seen] values, those the parent edited. */
@Serializable
data class UpdateRewardRequest(
    val values: RewardValuesDto,
    val seen: RewardValuesDto
)

/** A child asks for a reward. Refused with 409 if it no longer costs [seenPointCost]. */
@Serializable
data class AskForRewardRequest(
    val id: String,
    val rewardId: String,
    val seenPointCost: Int
)

/** A parent approves or declines, a child cancels. */
@Serializable
data class CloseRewardRequest(
    val status: RewardRequestStatus
)
