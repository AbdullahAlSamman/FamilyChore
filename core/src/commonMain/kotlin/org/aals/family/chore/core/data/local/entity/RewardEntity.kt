package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "rewards")
data class RewardEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val title: String,
    val description: String,
    val pointCost: Int,
    val iconName: String?,
    val createdAt: Long,
    val isRemoved: Boolean = false
)
