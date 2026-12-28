package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.aals.family.chore.core.domain.model.RewardRequestStatus

@Entity(tableName = "reward_requests")
data class RewardRequestEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val rewardId: String,
    val userId: String,
    val rewardTitle: String,
    val pointCost: Int,
    val iconName: String?,
    val status: RewardRequestStatus,
    val createdAt: Long,
    val decidedBy: String?,
    val decidedAt: Long?
)
