package org.aals.family.chore.core.domain.model

import kotlinx.serialization.Serializable

/** What happened to one photo-proof submission. Submissions are never deleted, so a parent can compare attempts. */
@Serializable
enum class ProofOutcome {
    /** Waiting for the parent's review. */
    SUBMITTED,
    APPROVED,
    /** Sent back to the child to redo; a new live photo is required. */
    DECLINED,
    REJECTED
}

/** One photo-proof submission of a chore. */
@Serializable
data class ChoreProof(
    val fileId: String,
    val uploadedAt: Long,
    val outcome: ProofOutcome = ProofOutcome.SUBMITTED,
    val decidedAt: Long? = null
)

/**
 * All submissions of this chore, newest first. Chores stored before proof history existed only carry
 * [Chore.proofFileId]; that pointer is shown as a single submission.
 */
fun Chore.proofSubmissions(): List<ChoreProof> {
    if (proofs.isNotEmpty()) return proofs.sortedByDescending { it.uploadedAt }
    val legacy = proofFileId?.takeIf { it.isNotBlank() } ?: return emptyList()
    return listOf(ChoreProof(fileId = legacy, uploadedAt = updatedAt))
}
