package org.aals.family.chore.core.domain.validation

import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.util.Error

/**
 * Validation rules for chore fields.
 *
 * Rules (CLAUDE.md "Validation"):
 * - `name`: letters (any language) + numbers (+ spaces), max 80, at least one letter, no name of a default behavior.
 * - `points`: integer, > 0 and <= 1000.
 * - `penalty`: integer, 0 (none) to 1000.
 * - `activeDays`: ISO days 1-7; a weekly chore needs at least one.
 * - `assignee`: a non-blank member id is required.
 * - `iconName`: optional, max [ChoreValidator.ICON_NAME_MAX_LENGTH] (preset key, stored file name or a device file path).
 */
sealed interface ChoreValidationError : Error {
    enum class NameError : ChoreValidationError {
        EMPTY,
        TOO_SHORT,
        TOO_LONG,
        INVALID_CHARACTERS,
        IS_BEHAVIOR
    }
    enum class PointsError : ChoreValidationError {
        INVALID_NUMBER,
        NEGATIVE,
        ZERO,
        TOO_HIGH
    }
    enum class PenaltyError : ChoreValidationError {
        INVALID_NUMBER,
        NEGATIVE,
        TOO_HIGH
    }
    enum class ActiveDaysError : ChoreValidationError {
        MISSING,
        INVALID_DAY
    }
    enum class AssigneeError : ChoreValidationError {
        MISSING
    }
    enum class IconNameError : ChoreValidationError {
        TOO_LONG,
        NOT_A_PRESET
    }
}

object ChoreValidator {

    const val NAME_MAX_LENGTH = 80
    const val POINTS_MAX = 1000
    const val PENALTY_MAX = 1000

    /**
     * Generous on purpose: the icon can be a device file path until the image upload replaces it, and
     * 4096 is the Linux `PATH_MAX`. The cap only stops oversized values from being stored and broadcast.
     */
    const val ICON_NAME_MAX_LENGTH = 4096

    private const val PRESET_PREFIX = "bundled:"
    private const val NAME_MIN_LENGTH = 3

    /** Validates a chore name: letters/numbers (+ spaces), 3-80 length, at least one letter, no default behavior. */
    fun validateName(name: String): ChoreValidationError.NameError? {
        val trimmedName = name.trim()
        return when {
            trimmedName.isBlank() -> ChoreValidationError.NameError.EMPTY
            trimmedName.length < NAME_MIN_LENGTH -> ChoreValidationError.NameError.TOO_SHORT
            trimmedName.length > NAME_MAX_LENGTH -> ChoreValidationError.NameError.TOO_LONG
            !trimmedName.all { it.isLetterOrMark() || it.isDigit() || it.isWhitespace() } -> ChoreValidationError.NameError.INVALID_CHARACTERS
            trimmedName.none { it.isLetter() && !it.isWhitespace() } -> ChoreValidationError.NameError.INVALID_CHARACTERS // at least one letter
            // Ledger entries without a behavior id are told apart by these names.
            BehaviorDefaults.names.any { it.equals(trimmedName, ignoreCase = true) } -> ChoreValidationError.NameError.IS_BEHAVIOR
            else -> null
        }
    }

    /** Validates points: must be a positive integer between 1 and 1000. */
    fun validatePoints(points: Int): ChoreValidationError.PointsError? {
        return when {
            points < 0 -> ChoreValidationError.PointsError.NEGATIVE
            points == 0 -> ChoreValidationError.PointsError.ZERO
            points > POINTS_MAX -> ChoreValidationError.PointsError.TOO_HIGH
            else -> null
        }
    }

    /** Validates points as typed: anything that is not a whole number is [ChoreValidationError.PointsError.INVALID_NUMBER]. */
    fun validatePoints(points: String): ChoreValidationError.PointsError? {
        val number = points.trim().toIntOrNull() ?: return ChoreValidationError.PointsError.INVALID_NUMBER
        return validatePoints(number)
    }

    /** Validates the penalty: 0 (none) to [PENALTY_MAX]. */
    fun validatePenalty(penalty: Int): ChoreValidationError.PenaltyError? = when {
        penalty < 0 -> ChoreValidationError.PenaltyError.NEGATIVE
        penalty > PENALTY_MAX -> ChoreValidationError.PenaltyError.TOO_HIGH
        else -> null
    }

    /** Validates the penalty as typed: anything that is not a whole number is [ChoreValidationError.PenaltyError.INVALID_NUMBER]. */
    fun validatePenalty(penalty: String): ChoreValidationError.PenaltyError? {
        val number = penalty.trim().toIntOrNull() ?: return ChoreValidationError.PenaltyError.INVALID_NUMBER
        return validatePenalty(number)
    }

    /** Validates the ISO weekdays (1=Monday .. 7=Sunday), each at most once: a weekly chore needs at least one. */
    fun validateActiveDays(recurrence: Recurrence, activeDays: Collection<Int>): ChoreValidationError.ActiveDaysError? = when {
        activeDays.any { it !in 1..7 } || activeDays.toSet().size != activeDays.size -> ChoreValidationError.ActiveDaysError.INVALID_DAY
        recurrence == Recurrence.WEEKLY && activeDays.isEmpty() -> ChoreValidationError.ActiveDaysError.MISSING
        else -> null
    }

    /** Validates an optional icon name: null or at most [ICON_NAME_MAX_LENGTH] characters. */
    fun validateIconName(iconName: String?): ChoreValidationError.IconNameError? =
        if (iconName != null && iconName.length > ICON_NAME_MAX_LENGTH) ChoreValidationError.IconNameError.TOO_LONG else null

    /** Validates the icon of a preset change: `bundled:<preset>`, or `bundled:` alone to remove the picture. */
    fun validatePresetIcon(iconName: String): ChoreValidationError.IconNameError? =
        validateIconName(iconName)
            ?: if (iconName.startsWith(PRESET_PREFIX)) null else ChoreValidationError.IconNameError.NOT_A_PRESET

    fun validateAssignee(assigneeId: String?): ChoreValidationError.AssigneeError? {
        return if (assigneeId.isNullOrBlank()) {
            ChoreValidationError.AssigneeError.MISSING
        } else {
            null
        }
    }
}
