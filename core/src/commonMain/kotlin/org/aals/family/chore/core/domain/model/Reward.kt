package org.aals.family.chore.core.domain.model

/** Something the children of a family can exchange points for. */
data class Reward(
    val id: String,
    val familyId: String,
    val title: String,
    /** Empty if there is none. */
    val description: String,
    val pointCost: Int,
    /** `bundled:<preset>`, or null without a picture. */
    val iconName: String? = null,
    /** List order: oldest first. */
    val createdAt: Long
)
