package org.aals.family.chore.core.data.local.entity

import androidx.room.Entity

@Entity(primaryKeys = ["id", "familyId"])
data class ChoreEntity(
    val id: String,
    val familyId: String,
    val name: String,
    val description: String?,
    val points: Int,
    val status: String, // Stored as name of ChoreStatus enum
    val assignedTo: String,
    val createdBy: String,
    val createdAt: Long,
    val updatedAt: Long,
    val recurrence: String = "NONE", // Recurrence enum name
    val activeDays: String = "", // Comma-separated list of integers
    val activeWindowStart: Int? = null,
    val activeWindowEnd: Int? = null,
    val penalty: Int = 0,
    val requiresPhotoProof: Boolean = false,
    val iconName: String? = null,
    val parentChoreId: String? = null,
    val dueDate: Long? = null,
    val proofFileId: String? = null,
    val proofs: String = "[]", // JSON list of ChoreProofDto, see ChoreProofMappers
    // T51 pending sync, local only (never sent to the server or mapped to the domain model).
    val syncState: String = SyncState.SYNCED.name,
    // Status change waiting for the server: who made it and when (the server checks the active window at that time).
    val pendingAdminId: String? = null,
    val pendingActionAt: Long? = null,
    // Status the server last confirmed while a status change is queued; restored when the server refuses it.
    val confirmedStatus: String? = null
)
