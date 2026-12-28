package org.aals.family.chore.core.data.mapper

import org.aals.family.chore.core.data.local.entity.RewardEntity
import org.aals.family.chore.core.data.local.entity.RewardRequestEntity
import org.aals.family.chore.core.data.remote.dto.RewardDto
import org.aals.family.chore.core.data.remote.dto.RewardRequestDto
import org.aals.family.chore.core.data.remote.dto.RewardValuesDto
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest

fun RewardDto.toReward() = Reward(id, familyId, title, description, pointCost, iconName, createdAt)

fun RewardEntity.toReward() = Reward(id, familyId, title, description, pointCost, iconName, createdAt)

fun Reward.toEntity() = RewardEntity(id, familyId, title, description, pointCost, iconName, createdAt)

fun Reward.toDto() = RewardDto(id, familyId, title, description, pointCost, iconName, createdAt)

fun Reward.toValuesDto() = RewardValuesDto(title, description, pointCost, iconName)

fun RewardRequestDto.toRewardRequest() =
    RewardRequest(id, familyId, rewardId, userId, rewardTitle, pointCost, iconName, status, createdAt, decidedBy, decidedAt)

fun RewardRequestEntity.toRewardRequest() =
    RewardRequest(id, familyId, rewardId, userId, rewardTitle, pointCost, iconName, status, createdAt, decidedBy, decidedAt)

fun RewardRequest.toEntity() =
    RewardRequestEntity(id, familyId, rewardId, userId, rewardTitle, pointCost, iconName, status, createdAt, decidedBy, decidedAt)

fun RewardRequest.toDto() =
    RewardRequestDto(id, familyId, rewardId, userId, rewardTitle, pointCost, iconName, status, createdAt, decidedBy, decidedAt)
