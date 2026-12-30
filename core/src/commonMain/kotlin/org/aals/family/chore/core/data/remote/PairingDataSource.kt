package org.aals.family.chore.core.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.url
import org.aals.family.chore.core.data.remote.dto.AddUserRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingRequest
import org.aals.family.chore.core.data.remote.dto.ConfirmPairingResponse
import org.aals.family.chore.core.data.remote.dto.CreateFamilyRequest
import org.aals.family.chore.core.data.remote.dto.CreateFamilyResponse
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenRequest
import org.aals.family.chore.core.data.remote.dto.GeneratePairingTokenResponse
import org.aals.family.chore.core.data.remote.dto.InviteStatusRequest
import org.aals.family.chore.core.data.remote.dto.InviteStatusResponse
import org.aals.family.chore.core.data.remote.dto.PairingUsersRequest
import org.aals.family.chore.core.data.remote.dto.PairingUsersResponse
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.data.remote.dto.SetupPinRequest
import org.aals.family.chore.core.data.remote.dto.StartSessionRequest
import org.aals.family.chore.core.data.remote.dto.UpdateUserSettingsRequest
import org.aals.family.chore.core.data.remote.dto.VerifyPinRequest
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

class PairingDataSource(
    private val httpClient: HttpClient
) {
    suspend fun createFamily(
        familyName: String,
        parentNickname: String,
        hashedPin: String
    ): Result<CreateFamilyResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/family/create",
            body = CreateFamilyRequest(familyName, parentNickname, hashedPin)
        )
    }

    suspend fun getFamilies(): Result<List<Family>, DataError.Network> {
        return httpClient.get(
            route = "auth/families"
        )
    }

    suspend fun generatePairingToken(
        familyId: String
    ): Result<GeneratePairingTokenResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/pair/generate",
            body = GeneratePairingTokenRequest(familyId)
        )
    }

    suspend fun getInviteStatus(
        familyId: String,
        pairingToken: String
    ): Result<InviteStatusResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/pair/status",
            body = InviteStatusRequest(familyId, pairingToken)
        )
    }

    suspend fun getPairingUsers(
        pairingToken: String
    ): Result<PairingUsersResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/pair/users",
            body = PairingUsersRequest(pairingToken)
        )
    }

    suspend fun getFamilyMembers(
        familyId: String
    ): Result<PairingUsersResponse, DataError.Network> {
        return httpClient.get(
            route = "auth/family/$familyId/users"
        )
    }

    suspend fun addFamilyMember(
        familyId: String,
        nickname: String,
        role: UserRole,
        pin: String? = null,
        requiresPin: Boolean = true
    ): Result<User, DataError.Network> {
        return httpClient.post(
            route = "auth/family/$familyId/user",
            body = AddUserRequest(nickname, role, pin, requiresPin)
        )
    }

    suspend fun updateUserPinRequirement(
        userId: String,
        requiresPin: Boolean
    ): Result<Unit, DataError.Network> {
        return httpClient.patch(
            route = "auth/user/$userId/settings",
            body = UpdateUserSettingsRequest(requiresPin)
        )
    }

    suspend fun confirmPairing(
        pairingToken: String,
        userId: String
    ): Result<ConfirmPairingResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/pair/confirm",
            body = ConfirmPairingRequest(pairingToken, userId)
        )
    }

    suspend fun setupPin(
        userId: String,
        pin: String
    ): Result<Unit, DataError.Network> {
        return httpClient.post<SetupPinRequest, Unit>(
            route = "auth/pin/setup",
            body = SetupPinRequest(userId, pin)
        )
    }

    suspend fun verifyPin(
        userId: String,
        pin: String
    ): Result<SessionResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/pin/verify",
            body = VerifyPinRequest(userId, pin)
        )
    }

    /** PIN-less session; the server grants it only to children without a PIN. */
    suspend fun startSession(userId: String): Result<SessionResponse, DataError.Network> {
        return httpClient.post(
            route = "auth/session",
            body = StartSessionRequest(userId)
        )
    }

    /** Revokes [sessionToken] on the server; sent explicitly because storage is already cleared. */
    suspend fun logout(sessionToken: String): Result<Unit, DataError.Network> {
        return safeCall {
            httpClient.post {
                url("auth/logout")
                bearerAuth(sessionToken)
            }
        }
    }

    suspend fun getUser(userId: String): Result<User, DataError.Network> {
        return httpClient.get(
            route = "auth/user/$userId"
        )
    }
}
