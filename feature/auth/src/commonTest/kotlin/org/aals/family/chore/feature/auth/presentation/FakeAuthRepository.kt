package org.aals.family.chore.feature.auth.presentation

import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

class FakeAuthRepository : AuthRepository {
    var users = mutableListOf<User>()
    var families = mutableListOf<Family>()
    var pairingToken = "default_token"
    var error: DataError.Network? = null

    var createdWithPin: String? = null

    override suspend fun createFamily(familyName: String, parentNickname: String, pin: String): Result<User, DataError.Network> {
        createdWithPin = pin
        return error?.let { Result.Error(it) } ?: Result.Success(User("1", "family1", parentNickname, org.aals.family.chore.core.domain.model.UserRole.PARENT, 0))
    }

    var getFamiliesCalls = 0

    override suspend fun getFamilies(): Result<List<Family>, DataError.Network> {
        getFamiliesCalls++
        return error?.let { Result.Error(it) } ?: Result.Success(families)
    }

    override suspend fun getInviteStatus(familyId: String, pairingToken: String): Result<InviteStatus, DataError.Network> =
        Result.Error(DataError.Network.UNKNOWN)
    override suspend fun generatePairingToken(familyId: String): Result<String, DataError.Network> {
        return error?.let { Result.Error(it) } ?: Result.Success(pairingToken)
    }

    override suspend fun getPairingUsers(pairingToken: String): Result<List<User>, DataError.Network> {
        return error?.let { Result.Error(it) } ?: Result.Success(users)
    }

    override fun observeFamilyMembers(familyId: String) = kotlinx.coroutines.flow.flowOf(users.toList())
    override suspend fun getSavedFamilyMembers(familyId: String): List<User> = users

    var getFamilyMembersCalls = 0

    override suspend fun getFamilyMembers(familyId: String): Result<List<User>, DataError.Network> {
        getFamilyMembersCalls++
        return error?.let { Result.Error(it) } ?: Result.Success(users)
    }

    val confirmedUserIds = mutableListOf<String>()

    override suspend fun confirmPairing(pairingToken: String, userId: String): Result<User, DataError.Network> {
        confirmedUserIds += userId
        return error?.let { Result.Error(it) } ?: Result.Success(users.find { it.id == userId } ?: User(userId, "family1", "User", org.aals.family.chore.core.domain.model.UserRole.CHILD, 0))
    }

    override suspend fun setupPin(userId: String, pin: String): Result<Unit, DataError.Network> {
        return error?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    /** When set, [verifyPin] fails with it (e.g. TOO_MANY_REQUESTS during a lockout). */
    var verifyPinError: DataError.Network? = null

    /** When set, [verifyPin] suspends until it completes. */
    var verifyPinGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun verifyPin(userId: String, pin: String): Result<Unit, DataError.Network> {
        verifyPinGate?.await()
        return (error ?: verifyPinError)?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    override suspend fun addFamilyMember(
        familyId: String,
        nickname: String,
        role: UserRole,
        pin: String?,
        requiresPin: Boolean
    ): Result<User, DataError.Network> {
        val user = User("new", familyId, nickname, role, 0, requiresPin)
        users.add(user)
        return error?.let { Result.Error(it) } ?: Result.Success(user)
    }

    override suspend fun updateUserPinRequirement(
        userId: String,
        requiresPin: Boolean
    ): Result<Unit, DataError.Network> {
        return error?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    var getUserCalls = 0

    override suspend fun getUser(userId: String): Result<User, DataError.Network> {
        getUserCalls++
        val user = users.find { it.id == userId } ?: User(userId, "family1", "User", org.aals.family.chore.core.domain.model.UserRole.CHILD, 0)
        return error?.let { Result.Error(it) } ?: Result.Success(user)
    }

    val selectedUserIds = mutableListOf<String>()
    /** When set, [selectUser] fails with it while other calls succeed. */
    var selectUserError: DataError.Network? = null

    override suspend fun selectUser(userId: String): Result<Unit, DataError.Network> {
        selectedUserIds += userId
        return (error ?: selectUserError)?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    var signOutCalls = 0
    /** When set, [signOut] suspends until it completes. */
    var signOutGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun signOut() {
        signOutCalls++
        signOutGate?.await()
    }

    override suspend fun renewSession() = org.aals.family.chore.core.domain.model.SessionRenewal.NotNeeded
    override suspend fun leaveFamily() = Unit

    override suspend fun getCurrentUser(): Result<User, DataError.Network> {
        return error?.let { Result.Error(it) } ?: Result.Success(users.firstOrNull() ?: User("1", "family1", "User", org.aals.family.chore.core.domain.model.UserRole.PARENT, 0))
    }
}
