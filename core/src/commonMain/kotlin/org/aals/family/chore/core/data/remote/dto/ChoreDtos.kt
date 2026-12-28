package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.Recurrence

@Serializable
data class ChoreDto(
    val id: String,
    val familyId: String,
    val name: String,
    val description: String?,
    val points: Int,
    val status: ChoreStatus,
    val assignedTo: String,
    val createdBy: String,
    val createdAt: Long,
    val updatedAt: Long,
    val recurrence: Recurrence = Recurrence.NONE,
    val activeDays: List<Int> = emptyList(),
    val activeWindowStart: Int? = null,
    val activeWindowEnd: Int? = null,
    val penalty: Int = 0,
    val requiresPhotoProof: Boolean = false,
    val iconName: String? = null,
    val parentChoreId: String? = null,
    val dueDate: Long? = null,
    val proofFileId: String? = null,
    val proofs: List<ChoreProofDto> = emptyList()
)

@Serializable
data class ChoreProofDto(
    val fileId: String,
    val uploadedAt: Long,
    val outcome: ProofOutcome = ProofOutcome.SUBMITTED,
    val decidedAt: Long? = null
)

@Serializable
data class CreateChoreRequest(
    val id: String? = null,
    val familyId: String,
    val name: String,
    val description: String?,
    val points: Int,
    val assignedTo: String,
    val createdBy: String,
    val recurrence: Recurrence = Recurrence.NONE,
    val activeDays: List<Int> = emptyList(),
    val activeWindowStart: Int? = null,
    val activeWindowEnd: Int? = null,
    val penalty: Int = 0,
    val requiresPhotoProof: Boolean = false,
    val iconName: String? = null,
    val parentChoreId: String? = null,
    val dueDate: Long? = null
)

/**
 * Sent with a status change by apps that leave a decision's points to the server (T39). Without it the server
 * records none, because an older app posts its own entry. A header, as an older server refuses unknown body fields.
 */
const val SERVER_RECORDS_POINTS_HEADER = "X-Server-Records-Points"

@Serializable
data class UpdateChoreStatusRequest(
    val choreId: String,
    val familyId: String,
    val newStatus: ChoreStatus,
    val adminId: String? = null,
    // Not read any more: the server uses its own clock. Kept because it refuses unknown fields of older apps.
    val clientMinutesOfDay: Int? = null,
    val clientIsoDayOfWeek: Int? = null
)

/** [iconName] is `bundled:<preset>`, or `bundled:` alone for no picture; photos go to the image route. */
@Serializable
data class UpdateChoreIconRequest(
    val iconName: String
)

/** Family news on the chore WebSocket besides chores, which are sent as a bare [ChoreDto]; older apps skip it. */
@Serializable
data class SyncEventDto(
    val event: SyncEvent
)

@Serializable
enum class SyncEvent {
    /** This device is registered from now on: pull what it missed before. */
    SUBSCRIBED,

    /** The points ledger changed: pull the transactions. */
    LEDGER_CHANGED,

    /** The behavior list changed: parents pull it. */
    BEHAVIORS_CHANGED,

    /** A reward or a request changed: pull them. Says no more, as every member of the family gets it. */
    REWARDS_CHANGED,

    /** A member was added or changed: pull the members. */
    MEMBERS_CHANGED
}

@Serializable
data class ChoresResponse(
    val chores: List<ChoreDto>
)

@Serializable
data class FileUploadResponseDto(
    val fileId: String
)
