package org.aals.family.chore.core.data.remote.dto

import kotlinx.serialization.Serializable
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole

@Serializable
data class CreateFamilyRequest(
    val familyName: String,
    val parentNickname: String,
    /** SHA-256 of the founder's PIN: set with the family, so no window exists without a parent PIN. */
    val pin: String
)

@Serializable
data class CreateFamilyResponse(
    val familyId: String,
    val parentUser: User,
    /** Family-scoped device credential; kept on logout so the device can sign a user in again. */
    val deviceToken: String,
    /** Session of [parentUser]; cleared on logout. */
    val sessionToken: String
)

@Serializable
data class GeneratePairingTokenRequest(
    val familyId: String
)

@Serializable
data class GeneratePairingTokenResponse(
    val pairingToken: String
)

/** Asked by the parent who shows the code. */
@Serializable
data class InviteStatusRequest(
    val familyId: String,
    val pairingToken: String
)

@Serializable
data class InviteStatusResponse(
    val status: InviteStatus
)

/** The pairing code goes in the body, never in the URL: URLs are logged. */
@Serializable
data class PairingUsersRequest(
    val pairingToken: String
)

@Serializable
data class PairingUsersResponse(
    val familyName: String?,
    val users: List<User>
)

@Serializable
data class ConfirmPairingRequest(
    val pairingToken: String,
    val userId: String
)

@Serializable
data class ConfirmPairingResponse(
    val familyId: String,
    val user: User,
    /** Family-scoped device credential; a user session comes from PIN verify or [StartSessionRequest]. */
    val deviceToken: String
)

/** Signs in a child that needs no PIN; sent with the device credential. */
@Serializable
data class StartSessionRequest(
    val userId: String
)

/** Answer to PIN verify and [StartSessionRequest]: the signed-in user and its session token. */
@Serializable
data class SessionResponse(
    val user: User,
    val sessionToken: String
)

@Serializable
data class SetupPinRequest(
    val userId: String,
    val pin: String
)

@Serializable
data class VerifyPinRequest(
    val userId: String,
    val pin: String
)

@Serializable
data class AddUserRequest(
    val nickname: String,
    val role: UserRole,
    val pin: String? = null,
    val requiresPin: Boolean = true
)

@Serializable
data class UpdateUserSettingsRequest(
    val requiresPin: Boolean
)
