package org.aals.family.chore.core.domain.model

/** One entry of a family's behavior list; [points] is negative for a bad behavior. */
data class BehaviorItem(
    val id: String,
    val familyId: String,
    val name: String,
    val points: Int,
    /** List order: oldest first. */
    val createdAt: Long
) {
    val isPositive: Boolean get() = points >= 0
}
