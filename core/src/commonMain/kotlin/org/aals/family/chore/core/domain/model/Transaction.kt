package org.aals.family.chore.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Transaction(
    val id: String,
    val familyId: String,
    val userId: String,
    val adminId: String?,
    val amount: Int,
    val type: TransactionType,
    val timestamp: Long,
    /** What the points are for: the name of the chore or behavior at that moment. */
    val note: String? = null,
    /** Set for behavior points, null for chore points. */
    val behaviorId: String? = null,
    /** The parent's own words; the child can read them. */
    val comment: String? = null,
    /** The deduction whose points this entry gives back. */
    val revertsId: String? = null
)

@Serializable
enum class TransactionType {
    CHORE,
    BONUS,
    PENALTY,

    /** Points exchanged for a reward; written only when a parent approves the request. */
    REDEMPTION
}
