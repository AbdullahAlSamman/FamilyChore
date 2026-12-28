package org.aals.family.chore.core.domain.validation

import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.util.Error

/**
 * Validation rules for behaviors and the ledger entries made from them.
 *
 * Rules (CLAUDE.md "Validation"):
 * - `behaviorName`: letters (any language) + spaces, 3-80.
 * - `behaviorPoints`: integer, 1-1000; the sign says good or bad.
 * - `behaviorComment`: optional, any text, max 400.
 */
sealed interface BehaviorValidationError : Error {
    enum class NameError : BehaviorValidationError { EMPTY, TOO_SHORT, TOO_LONG, INVALID_CHARACTERS }
    enum class PointsError : BehaviorValidationError { INVALID_NUMBER, NEGATIVE, ZERO, TOO_HIGH }
    enum class CommentError : BehaviorValidationError { TOO_LONG }

    /** Only for the server's answer: the app never builds such an entry. */
    enum class EntryError : BehaviorValidationError { AMOUNT_OUT_OF_RANGE, WRONG_TYPE, NOTE_TOO_LONG, MISSING_BEHAVIOR }
}

object BehaviorValidator {
    const val NAME_MIN_LENGTH = 3
    const val NAME_MAX_LENGTH = 80
    const val POINTS_MAX = 1000
    const val COMMENT_MAX_LENGTH = 400

    /** Matches the server `note` column. */
    const val NOTE_MAX_LENGTH = 255

    fun validateName(name: String): BehaviorValidationError.NameError? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> BehaviorValidationError.NameError.EMPTY
            trimmed.length < NAME_MIN_LENGTH -> BehaviorValidationError.NameError.TOO_SHORT
            trimmed.length > NAME_MAX_LENGTH -> BehaviorValidationError.NameError.TOO_LONG
            !trimmed.all { it.isLetterOrMark() || it.isWhitespace() } -> BehaviorValidationError.NameError.INVALID_CHARACTERS
            trimmed.none { it.isLetter() } -> BehaviorValidationError.NameError.INVALID_CHARACTERS
            else -> null
        }
    }

    /** Points as typed, without a sign. */
    fun validatePoints(points: String): BehaviorValidationError.PointsError? {
        val number = points.trim().toIntOrNull() ?: return BehaviorValidationError.PointsError.INVALID_NUMBER
        return if (number < 0) BehaviorValidationError.PointsError.NEGATIVE else validateSignedPoints(number)
    }

    /** Points as stored: negative for a bad behavior. */
    fun validateSignedPoints(points: Int): BehaviorValidationError.PointsError? = when {
        points == 0 -> BehaviorValidationError.PointsError.ZERO
        points !in -POINTS_MAX..POINTS_MAX -> BehaviorValidationError.PointsError.TOO_HIGH
        else -> null
    }

    fun validateComment(comment: String?): BehaviorValidationError.CommentError? =
        if (comment != null && comment.length > COMMENT_MAX_LENGTH) BehaviorValidationError.CommentError.TOO_LONG else null

    /** Gives back points from before [Transaction.behaviorId] existed; those are known by a default's name. */
    private val Transaction.isOldGiveBack: Boolean
        get() = note in BehaviorDefaults.names && amount > 0 && type == TransactionType.BONUS

    /** Errors by field. Chore entries of older apps come here too: their notes may hold digits, so only behavior notes are names. */
    fun validateEntry(entry: Transaction): Map<String, BehaviorValidationError> = buildMap {
        validateComment(entry.comment)?.let { put("comment", it) }
        // Only an approved request takes points for a reward.
        if (entry.type == TransactionType.REDEMPTION) put("type", BehaviorValidationError.EntryError.WRONG_TYPE)
        if (entry.behaviorId == null) {
            if (entry.revertsId != null && !entry.isOldGiveBack) put("behaviorId", BehaviorValidationError.EntryError.MISSING_BEHAVIOR)
            if (entry.amount !in -POINTS_MAX..POINTS_MAX) put("amount", BehaviorValidationError.EntryError.AMOUNT_OUT_OF_RANGE)
            if ((entry.note?.length ?: 0) > NOTE_MAX_LENGTH) put("note", BehaviorValidationError.EntryError.NOTE_TOO_LONG)
        } else {
            validateSignedPoints(entry.amount)?.let { put("amount", it) }
            val note = entry.note.orEmpty()
            // Stored as sent, so spaces around the name count too.
            val nameError = if (note.length > NAME_MAX_LENGTH) BehaviorValidationError.NameError.TOO_LONG else validateName(note)
            nameError?.let { put("note", it) }
            val expected = if (entry.amount > 0) TransactionType.BONUS else TransactionType.PENALTY
            if (entry.type != expected) put("type", BehaviorValidationError.EntryError.WRONG_TYPE)
        }
    }
}
