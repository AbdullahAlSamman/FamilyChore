package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class BehaviorDto(
    val id: String,
    val familyId: String,
    val name: String,
    val points: Int,
    val createdAt: Long
)

@Serializable
data class BehaviorsResponse(
    val behaviors: List<BehaviorDto>
)

/** [id] comes from the app, so a repeated create adds nothing. */
@Serializable
data class CreateBehaviorRequest(
    val id: String,
    val name: String,
    val points: Int
)

@Serializable
data class UpdateBehaviorRequest(
    val name: String,
    val points: Int
)
