package org.aals.family.chore.core.domain.model

/** A child's wish for a reward; title, price and icon are copies, so later edits of the reward never change it. */
data class RewardRequest(
    val id: String,
    val familyId: String,
    val rewardId: String,
    val userId: String,
    val rewardTitle: String,
    val pointCost: Int,
    val iconName: String? = null,
    val status: RewardRequestStatus = RewardRequestStatus.OPEN,
    val createdAt: Long,
    /** The parent who decided, or the child who cancelled. */
    val decidedBy: String? = null,
    val decidedAt: Long? = null
)

enum class RewardRequestStatus {
    /** Waits for a parent and reserves its points. */
    OPEN,
    APPROVED,
    DECLINED,

    /** Taken back by the child. */
    CANCELLED
}
