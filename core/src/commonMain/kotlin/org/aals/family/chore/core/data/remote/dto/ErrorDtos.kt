package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable

/** [ErrorResponse.code] of a submission or proof outside the chore's days or time window. */
const val OUTSIDE_TIME_WINDOW = "OUTSIDE_TIME_WINDOW"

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
