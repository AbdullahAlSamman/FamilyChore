package org.aals.family.chore.domain.repository

import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus

interface ChoreRepository {
    suspend fun getChoresByFamily(familyId: String): List<Chore>
    suspend fun getChoresByUser(userId: String, familyId: String): List<Chore>
    suspend fun getChoreById(choreId: String): Chore?
    suspend fun createChore(chore: Chore): Chore
    suspend fun updateChoreStatus(choreId: String, familyId: String, newStatus: ChoreStatus, adminId: String? = null, expectedStatus: ChoreStatus? = null): Boolean
    suspend fun updateChoreIcon(choreId: String, familyId: String, iconName: String): Boolean
    /** Gives instances of [templateId] that have no icon or [oldIconName] the template's [newIconName]; returns how many. */
    suspend fun updateInstanceIcons(templateId: String, familyId: String, oldIconName: String?, newIconName: String): Int
    /** Stores a new submission (history row) and moves the chore to PENDING_APPROVAL. */
    suspend fun updateChoreProof(choreId: String, familyId: String, proofFileId: String): Boolean
    /** True if [fileId] is one of this chore's proof submissions (current or past). */
    suspend fun isProofOfChore(choreId: String, familyId: String, fileId: String): Boolean
}
