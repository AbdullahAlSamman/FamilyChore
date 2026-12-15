package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class FamilyEntity(
    @PrimaryKey val id: String,
    val name: String
)
