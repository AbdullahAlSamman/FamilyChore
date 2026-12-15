package org.aals.family.chore.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class PairingToken(
    val token: String,
    val serverIp: String,
    val familyId: String? = null,
    val userId: String? = null,
    val familyName: String? = null,
    /** Role of the invited user when the invite targets a specific user; null for generic invites. */
    val role: UserRole? = null
)
