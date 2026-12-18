package org.aals.family.chore.core.domain.validation

import org.aals.family.chore.core.domain.util.Error

/**
 * Validation rules for entity ids (chore, transaction, user, family) sent between client and server.
 *
 * Rules (CLAUDE.md "Validation"):
 * - `id`: non-blank, max [IdValidator.MAX_LENGTH] characters, the size of the server `varchar` id columns.
 *
 * Ids are generated, never typed by the user, so these errors are not shown on a form; the server rejects
 * them with 400 `ErrorResponse` instead of failing the database insert with 500.
 */
enum class IdValidationError : Error {
    BLANK,
    TOO_LONG
}

object IdValidator : Validator<String, IdValidationError> {

    /** Matches the server `varchar("id", 50)` columns. A UUID is 36 characters. */
    const val MAX_LENGTH = 50

    override fun validate(input: String): IdValidationError? = when {
        input.isBlank() -> IdValidationError.BLANK
        input.length > MAX_LENGTH -> IdValidationError.TOO_LONG
        else -> null
    }
}
