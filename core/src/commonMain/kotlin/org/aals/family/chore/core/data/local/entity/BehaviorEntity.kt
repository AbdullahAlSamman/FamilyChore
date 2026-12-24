package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "behaviors")
data class BehaviorEntity(
    @PrimaryKey val id: String,
    val familyId: String,
    val name: String,
    val points: Int,
    val createdAt: Long,
    val isRemoved: Boolean = false
)
