package org.aals.family.chore.core.domain.model

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

@Serializable
enum class Recurrence {
    NONE,
    CUSTOM,
    DAILY,
    WEEKLY,
    MONTHLY
}

@Serializable
data class Chore(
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
    val activeDays: List<Int> = emptyList(), // 1=Monday .. 7=Sunday (ISO-8601)
    val activeWindowStart: Int? = null, // minutes from midnight
    val activeWindowEnd: Int? = null,
    val penalty: Int = 0,
    val requiresPhotoProof: Boolean = false,
    val iconName: String? = null,
    val parentChoreId: String? = null, // null if this is a template
    val dueDate: Long? = null, // timestamp for the specific instance
    val proofFileId: String? = null, // current submission under review; null once declined
    val proofs: List<ChoreProof> = emptyList() // every submission, kept for comparison and audit
)

/** Id of the instance of [templateId] for [date], the same in every time zone. */
fun recurringInstanceId(templateId: String, date: LocalDate): String = "${templateId}_$date"

/** Read from the id, as [Chore.dueDate] shifts with the time zone; ids from before #85 only have [Chore.dueDate]. */
fun Chore.instanceDate(timeZone: TimeZone): LocalDate? {
    val template = parentChoreId ?: return null
    val dateInId = id.removePrefix("${template}_").let { suffix -> runCatching { LocalDate.parse(suffix) }.getOrNull() }
    return dateInId ?: dueDate?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(timeZone).date }
}

/**
 * `adminId` sent with status changes the app makes on its own (no parent involved), e.g. the daily
 * auto-reject of missed recurring instances in `ChoreGenerationUseCase`.
 */
const val SYSTEM_ACTOR_ID = "system"

@Serializable
enum class ChoreStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    PENDING_APPROVAL,
    APPROVED,
    REJECTED,
    /** Missed, but a parent took no penalty. */
    EXCUSED
}
