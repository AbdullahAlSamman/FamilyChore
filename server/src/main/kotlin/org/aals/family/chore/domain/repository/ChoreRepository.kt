package org.aals.family.chore.domain.repository

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus

interface ChoreRepository {
    suspend fun getChoresByFamily(familyId: String): List<Chore>
    suspend fun getChoresByUser(userId: String, familyId: String): List<Chore>
    suspend fun getChoreById(choreId: String): Chore?

    // Every write is audited under its actorId: a user, or SYSTEM_ACTOR_ID for the chore job.

    suspend fun createChore(chore: Chore, actorId: String): Chore

    /**
     * Also records the points of a parent's approval or rejection, in the same DB transaction, unless
     * [recordPoints] is false (an app from before T39 posts its own entry).
     */
    suspend fun updateChoreStatus(
        choreId: String,
        familyId: String,
        newStatus: ChoreStatus,
        actorId: String,
        expectedStatus: ChoreStatus? = null,
        recordPoints: Boolean = true
    ): Boolean
    suspend fun updateChoreIcon(choreId: String, familyId: String, iconName: String, actorId: String): Boolean
    /** Gives instances of [templateId] that have no icon or [oldIconName] the template's [newIconName]; returns how many. */
    suspend fun updateInstanceIcons(templateId: String, familyId: String, oldIconName: String?, newIconName: String, actorId: String): Int
    /** Stores a new submission (history row) and moves the chore to PENDING_APPROVAL. */
    suspend fun updateChoreProof(choreId: String, familyId: String, proofFileId: String, actorId: String): Boolean
    /** True if [fileId] is one of this chore's proof submissions (current or past). */
    suspend fun isProofOfChore(choreId: String, familyId: String, fileId: String): Boolean
}
