package org.aals.family.chore.core.domain.validation

import org.aals.family.chore.core.domain.util.Error

/**
 * Validation rules for rewards.
 *
 * Rules (CLAUDE.md "Validation"):
 * - `rewardTitle`: letters (any language) + digits + spaces, max 80, at least one letter.
 * - `rewardDescription`: optional, any text, max 255.
 * - `rewardPointCost`: integer, 1-10000.
 * - `iconName`: optional preset, see [ChoreValidator.validatePresetIcon].
 */
sealed interface RewardValidationError : Error {
    enum class TitleError : RewardValidationError { EMPTY, TOO_LONG, INVALID_CHARACTERS }
    enum class DescriptionError : RewardValidationError { TOO_LONG }
    enum class PointCostError : RewardValidationError { INVALID_NUMBER, NEGATIVE, ZERO, TOO_HIGH }
}

object RewardValidator {
    const val TITLE_MAX_LENGTH = 80

    /** Matches the server `description` column. */
    const val DESCRIPTION_MAX_LENGTH = 255

    /** Above the 1000 of a single chore, as children save up for a reward. */
    const val POINT_COST_MAX = 10_000

    fun validateTitle(title: String): RewardValidationError.TitleError? {
        val trimmed = title.trim()
        return when {
            trimmed.isEmpty() -> RewardValidationError.TitleError.EMPTY
            trimmed.length > TITLE_MAX_LENGTH -> RewardValidationError.TitleError.TOO_LONG
            !trimmed.all { it.isLetterOrMark() || it.isDigit() || it.isWhitespace() } -> RewardValidationError.TitleError.INVALID_CHARACTERS
            trimmed.none { it.isLetter() } -> RewardValidationError.TitleError.INVALID_CHARACTERS
            else -> null
        }
    }

    fun validateDescription(description: String): RewardValidationError.DescriptionError? =
        if (description.trim().length > DESCRIPTION_MAX_LENGTH) RewardValidationError.DescriptionError.TOO_LONG else null

    fun validatePointCost(pointCost: Int): RewardValidationError.PointCostError? = when {
        pointCost < 0 -> RewardValidationError.PointCostError.NEGATIVE
        pointCost == 0 -> RewardValidationError.PointCostError.ZERO
        pointCost > POINT_COST_MAX -> RewardValidationError.PointCostError.TOO_HIGH
        else -> null
    }

    /** The price as typed. */
    fun validatePointCost(pointCost: String): RewardValidationError.PointCostError? {
        val number = pointCost.trim().toIntOrNull() ?: return RewardValidationError.PointCostError.INVALID_NUMBER
        return validatePointCost(number)
    }
}
