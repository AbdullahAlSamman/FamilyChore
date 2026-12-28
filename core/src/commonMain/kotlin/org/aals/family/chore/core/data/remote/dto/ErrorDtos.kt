package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable

/** [ErrorResponse.code] of a submission or proof outside the chore's days or time window. */
const val OUTSIDE_TIME_WINDOW = "OUTSIDE_TIME_WINDOW"

/** [ErrorResponse.code] when a child has too few points for a reward. */
const val NOT_ENOUGH_POINTS = "NOT_ENOUGH_POINTS"

@Serializable
data class ErrorResponse(
    val message: String,
    val code: String? = null,
    val validationErrors: List<ValidationErrorDto>? = null
)

@Serializable
data class ValidationErrorDto(
    val field: String,
    val errorCode: String,
    val message: String
)
