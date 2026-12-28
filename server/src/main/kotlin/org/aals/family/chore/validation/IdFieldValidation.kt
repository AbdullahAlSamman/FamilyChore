package org.aals.family.chore.validation

import org.aals.family.chore.core.data.remote.dto.ValidationErrorDto
import org.aals.family.chore.core.domain.validation.IdValidationError
import org.aals.family.chore.core.domain.validation.IdValidator

/**
 * Checks the id fields of a request body with the shared [IdValidator], so an id longer than the
 * `varchar(50)` columns is answered with 400 instead of failing the insert with 500.
 *
 * @param required field name to value; validated always.
 * @param optional field name to value; validated only when not null.
 * @return one [ValidationErrorDto] per invalid field, empty when all ids are valid.
 */
fun validateIdFields(
    required: Map<String, String>,
    optional: Map<String, String?> = emptyMap()
): List<ValidationErrorDto> {
    val toCheck = required + optional.filterValues { it != null }.mapValues { it.value!! }
    return toCheck.mapNotNull { (field, value) ->
        IdValidator.validate(value)?.let { error -> ValidationErrorDto(field, error.name, error.message()) }
    }
}

/** Like [validateIdFields] for the id a child's device picks for a reward request, which has a stricter rule. */
fun validateRewardRequestId(id: String): List<ValidationErrorDto> =
    listOfNotNull(IdValidator.validateRewardRequestId(id)?.let { ValidationErrorDto("id", it.name, it.message()) })

private fun IdValidationError.message(): String = when (this) {
    IdValidationError.BLANK -> "Id must not be blank"
    IdValidationError.TOO_LONG -> "Id must be at most ${IdValidator.MAX_LENGTH} characters"
    IdValidationError.INVALID_CHARACTERS -> "Id may only have letters, digits and -"
}
