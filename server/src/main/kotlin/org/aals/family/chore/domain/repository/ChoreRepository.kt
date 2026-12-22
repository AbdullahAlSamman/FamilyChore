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
    /** Also gives [iconName] to the chore's instances with no icon or the replaced one, in the same DB transaction; null if there is no such chore. */
    suspend fun updateChoreIcon(choreId: String, familyId: String, iconName: String, actorId: String): ChoreIconChange?
    /** Stores a new submission (history row) and moves the chore to PENDING_APPROVAL. */
    suspend fun updateChoreProof(choreId: String, familyId: String, proofFileId: String, actorId: String): Boolean
    /** True if [fileId] is one of this chore's proof submissions (current or past). */
    suspend fun isProofOfChore(choreId: String, familyId: String, fileId: String): Boolean
}

/** A stored icon change: the icon it replaced and every chore that shows the new one because of it. */
data class ChoreIconChange(val previousIcon: String?, val changedIds: Set<String>)
