package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.aals.family.chore.core.data.local.dao.BehaviorDao
import org.aals.family.chore.core.data.local.dao.FamilyDao
import org.aals.family.chore.core.data.local.dao.UserDao
import org.aals.family.chore.core.data.local.entity.FamilyEntity
import org.aals.family.chore.core.data.local.entity.UserEntity
import org.aals.family.chore.core.data.mapper.toEntity
import org.aals.family.chore.core.data.remote.PairingDataSource
import org.aals.family.chore.core.data.remote.dto.SessionResponse
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.model.UserSession
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.map
import org.aals.family.chore.core.domain.util.onSuccess
import org.aals.family.chore.core.domain.util.randomUUID
import org.aals.family.chore.core.domain.util.toPinHash
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.map as flowMap

class AuthRepositoryImpl(
    private val pairingDataSource: PairingDataSource,
    private val tokenStorage: TokenStorage,
    private val userDao: UserDao,
    private val familyDao: FamilyDao,
    private val behaviorDao: BehaviorDao,
    private val savedSignIns: SavedSignIns,
    private val connectivityRepository: ConnectivityRepository,
    private val timeProvider: TimeProvider,
    private val logger: Logger
) : AuthRepository {

    /** Who is signed in from saved data and what the server will need; in memory only. [pinHash] null: no PIN. */
    private class ViewOnlySignIn(val userId: String, val pinHash: String?)

    private var viewOnlySignIn: ViewOnlySignIn? = null

    /** Guards every change of who is signed in, so a late answer cannot bring back a signed-out user. */
    private val signInMutex = Mutex()

    override suspend fun createFamily(familyName: String, parentNickname: String, pin: String): Result<User, DataError.Network> {
        logger.d { "Creating family: $familyName with parent: $parentNickname" }
        val hashedPin = pin.toPinHash()
        
        if (tokenStorage.getOfflineMode() == true) {
            val familyId = randomUUID()
            val userId = randomUUID()
            val user = User(
                id = userId,
                familyId = familyId,
                nickname = parentNickname,
                role = UserRole.PARENT,
                requiresPin = true
            )
            
            familyDao.upsertFamily(FamilyEntity(id = familyId, name = familyName))
            userDao.upsertUser(user.toEntity().copy(pin = hashedPin))
            behaviorDao.upsertBehaviors(BehaviorDefaults.create(familyId, timeProvider.now()).map { it.toEntity() })
            
            tokenStorage.saveFamilyId(familyId)
            tokenStorage.saveUserId(userId)
            
            return Result.Success(user)
        }

        return pairingDataSource.createFamily(familyName, parentNickname, hashedPin).map { response ->
            logger.d { "Family created successfully: ${response.familyId}" }
            tokenStorage.saveFamilyId(response.familyId)
            tokenStorage.saveDeviceToken(response.deviceToken)
            saveSession(SessionResponse(response.parentUser, response.sessionToken), hashedPin)
            response.parentUser
        }
    }

    override suspend fun getFamilies(): Result<List<Family>, DataError.Network> {
        logger.d { "Fetching all families" }
        if (tokenStorage.getOfflineMode() == true) {
            return familyDao.getFamilies()
                .flowMap { entities -> entities.map { it.toDomain() } }
                .first().let { Result.Success(it) }
        }
        return pairingDataSource.getFamilies()
    }

    override suspend fun generatePairingToken(familyId: String): Result<String, DataError.Network> {
        logger.d { "Generating pairing token for family: $familyId" }
        return askServer { pairingDataSource.generatePairingToken(familyId) }.map { it.pairingToken }
    }

    override suspend fun getInviteStatus(familyId: String, pairingToken: String): Result<InviteStatus, DataError.Network> =
        askServer { pairingDataSource.getInviteStatus(familyId, pairingToken) }.map { it.status }

    override suspend fun getPairingUsers(pairingToken: String): Result<List<User>, DataError.Network> {
        logger.d { "Fetching users for pairing token" }
        return pairingDataSource.getPairingUsers(pairingToken).map { it.users }
    }

    override suspend fun getFamilyMembers(familyId: String): Result<List<User>, DataError.Network> {
        logger.d { "Fetching members for family: $familyId" }
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(getSavedFamilyMembers(familyId))
        }
        return pairingDataSource.getFamilyMembers(familyId).map { it.users }
            .onSuccess { members -> saveFamilyMembers(familyId, members) }
            .orSaved("members of family $familyId") {
                getSavedFamilyMembers(familyId).ifEmpty { null }
            }
    }

    override fun observeFamilyMembers(familyId: String): Flow<List<User>> =
        userDao.getUsers(familyId).flowMap { entities -> entities.map { it.toUser() } }.distinctUntilChanged()

    override suspend fun getSavedFamilyMembers(familyId: String): List<User> = observeFamilyMembers(familyId).first()

    override suspend fun addFamilyMember(
        familyId: String,
        nickname: String,
        role: UserRole,
        pin: String?,
        requiresPin: Boolean
    ): Result<User, DataError.Network> {
        val hashedPin = pin?.toPinHash()
        
        logger.d { "Adding family member: $nickname ($role) to family: $familyId (pin: ${pin != null}, requiresPin: $requiresPin)" }
        
        if (tokenStorage.getOfflineMode() == true) {
            val userId = randomUUID()
            val user = User(
                id = userId,
                familyId = familyId,
                nickname = nickname,
                role = role,
                requiresPin = requiresPin
            )
            userDao.upsertUser(user.toEntity().copy(pin = hashedPin))
            return Result.Success(user)
        }
        val add = suspend { pairingDataSource.addFamilyMember(familyId, nickname, role, hashedPin, requiresPin) }
        return if (hashedPin == null) add() else askPairedServer(add)
    }

    override suspend fun updateUserPinRequirement(
        userId: String,
        requiresPin: Boolean
    ): Result<Unit, DataError.Network> {
        logger.d { "Updating pin requirement for user: $userId to $requiresPin" }
        if (tokenStorage.getOfflineMode() == true) {
            val userEntity = userDao.getUserById(userId) ?: return Result.Error(DataError.Network.NOT_FOUND)
            userDao.upsertUser(userEntity.copy(requiresPin = requiresPin))
            return Result.Success(Unit)
        }
        return pairingDataSource.updateUserPinRequirement(userId, requiresPin)
    }

    override suspend fun getUser(userId: String): Result<User, DataError.Network> {
        logger.d { "Fetching user profile: $userId" }
        if (tokenStorage.getOfflineMode() == true) {
            return userDao.getUserById(userId)?.toUser()
                ?.let { Result.Success(it) } ?: Result.Error(DataError.Network.NOT_FOUND)
        }
        return askServer { pairingDataSource.getUser(userId) }.orSaved("user $userId") { getSavedUser(userId) }
    }

    override suspend fun selectUser(userId: String): Result<Unit, DataError.Network> {
        logger.d { "Selecting user for session: $userId" }
        if (tokenStorage.getOfflineMode() == true) {
            tokenStorage.saveUserId(userId)
            return Result.Success(Unit)
        }
        return signIn(userId, pinHash = null)
    }

    override suspend fun signOut() {
        val sessionToken = signInMutex.withLock {
            viewOnlySignIn = null
            tokenStorage.getToken().also { tokenStorage.clearAuth() }
        }
        if (sessionToken == null || tokenStorage.getOfflineMode() == true) return
        endServerSession(sessionToken)
    }

    private suspend fun endServerSession(sessionToken: String) {
        // Best effort: an unreachable server must not hold up sign-out; the token is gone locally anyway.
        val result = withTimeoutOrNull(LOGOUT_TIMEOUT) { pairingDataSource.logout(sessionToken) }
        if (result !is Result.Success) logger.w { "Server sign-out failed (${(result as? Result.Error)?.error ?: "timeout"})" }
    }

    override suspend fun confirmPairing(pairingToken: String, userId: String): Result<User, DataError.Network> {
        logger.d { "Confirming pairing for user: $userId" }
        return pairingDataSource.confirmPairing(pairingToken, userId).map { response ->
            logger.d { "Pairing confirmed for family: ${response.familyId}" }
            // A new family: drop any session of the previous one before storing the device credential.
            signInMutex.withLock {
                viewOnlySignIn = null
                tokenStorage.clearAuth()
            }
            tokenStorage.getFamilyId()?.takeIf { it != response.familyId }?.let { savedSignIns.forgetFamily(it) }
            tokenStorage.saveFamilyId(response.familyId)
            tokenStorage.saveDeviceToken(response.deviceToken)
            response.user
        }
    }

    override suspend fun leaveFamily() {
        tokenStorage.getFamilyId()?.let { savedSignIns.forgetFamily(it) }
        signInMutex.withLock {
            viewOnlySignIn = null
            tokenStorage.clearPairing()
        }
    }

    override suspend fun setupPin(userId: String, pin: String): Result<Unit, DataError.Network> {
        val hashedPin = pin.toPinHash()
        logger.d { "Setting up PIN for user: $userId (offline: ${tokenStorage.getOfflineMode()})" }
        
        if (tokenStorage.getOfflineMode() == true) {
            val userEntity = userDao.getUserById(userId) ?: return Result.Error(DataError.Network.NOT_FOUND)
            val updatedUser = userEntity.copy(pin = hashedPin)
            userDao.upsertUser(updatedUser)
            return Result.Success(Unit)
        }
        
        return askPairedServer { pairingDataSource.setupPin(userId, hashedPin) }
            .onSuccess { savedSignIns.changePin(userId, hashedPin) }
    }

    override suspend fun verifyPin(userId: String, pin: String): Result<Unit, DataError.Network> {
        val hashedPin = pin.toPinHash()
        logger.d { "Verifying PIN for user: $userId (offline: ${tokenStorage.getOfflineMode()})" }
        
        if (tokenStorage.getOfflineMode() == true) {
            val userEntity = userDao.getUserById(userId) ?: return Result.Error(DataError.Network.NOT_FOUND)
            return if (userEntity.pin == hashedPin) {
                tokenStorage.saveUserId(userId)
                Result.Success(Unit)
            } else {
                Result.Error(DataError.Network.UNAUTHORIZED)
            }
        }
        
        return signIn(userId, hashedPin)
    }

    /** Asks the server; checks what this device saved only when the server is down. [pinHash] null: no PIN. */
    private suspend fun signIn(userId: String, pinHash: String?): Result<Unit, DataError.Network> {
        val wasReachable = connectivityRepository.isServerReachable.first()
        if (wasReachable) {
            val answer = askPairedServer { startSession(userId, pinHash) }
            if (answer.isFromServer()) return answer.saveSession(pinHash)
        }
        val checked = savedSignIns.check(userId, pinHash)
        if (checked is Result.Success) {
            logger.i { "Server unreachable; user $userId signed in from saved data, view only" }
            saveViewOnlySignIn(ViewOnlySignIn(userId, pinHash))
            return checked
        }
        if (wasReachable) return checked
        // The server may be back since the last health check, and know a newer PIN.
        val isBack = withTimeoutOrNull(RECHECK_TIMEOUT) { connectivityRepository.checkHealth() } is Result.Success
        val answer = if (isBack) startSession(userId, pinHash) else return checked
        return if (answer.isFromServer()) answer.saveSession(pinHash) else checked
    }

    /** Not cancellable: once asked, the server may start a session, which has to be stored or ended. */
    private suspend fun startSession(userId: String, pinHash: String?): Result<SessionResponse, DataError.Network> =
        withContext(NonCancellable) {
            if (pinHash == null) pairingDataSource.startSession(userId) else pairingDataSource.verifyPin(userId, pinHash)
        }

    private fun Result<*, DataError.Network>.isFromServer(): Boolean =
        this !is Result.Error || error !in SERVER_UNREACHABLE_ERRORS

    private suspend fun Result<SessionResponse, DataError.Network>.saveSession(pinHash: String?): Result<Unit, DataError.Network> =
        map { session -> saveSession(session, pinHash) }

    /** Like [saveSession]: a cancelled caller signs no one in, nor out who signed in meanwhile. */
    private suspend fun saveViewOnlySignIn(signIn: ViewOnlySignIn) {
        val caller = currentCoroutineContext()
        withContext(NonCancellable) {
            signInMutex.withLock {
                caller.ensureActive()
                tokenStorage.saveViewOnlyUser(signIn.userId)
                if (caller.isActive) viewOnlySignIn = signIn else tokenStorage.clearAuth()
            }
        }
        caller.ensureActive()
    }

    /** A caller that is cancelled, e.g. by leaving the PIN screen, ends up signed out here and on the server. */
    private suspend fun saveSession(session: SessionResponse, pinHash: String?) {
        val caller = currentCoroutineContext()
        try {
            // Slow, so before the token is stored.
            savedSignIns.remember(session.user, pinHash)
            withContext(NonCancellable) {
                signInMutex.withLock {
                    caller.ensureActive()
                    tokenStorage.saveSession(UserSession(session.sessionToken, session.user.id))
                    viewOnlySignIn = null
                }
            }
            caller.ensureActive()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                signInMutex.withLock { if (tokenStorage.getToken() == session.sessionToken) tokenStorage.clearAuth() }
                endServerSession(session.sessionToken)
            }
            throw e
        }
    }

    /** While the server is known to be down nothing is sent: another server may have its address now. */
    private suspend fun <T> askServer(request: suspend () -> Result<T, DataError.Network>): Result<T, DataError.Network> =
        if (connectivityRepository.isServerReachable.first()) request() else SERVER_DOWN

    /** For a PIN hash: checks right before that the paired server answers, as the last check may be 30 s old. */
    private suspend fun <T> askPairedServer(request: suspend () -> Result<T, DataError.Network>): Result<T, DataError.Network> =
        // Not the error of the check: a 401 from something else must not read as a refused PIN.
        if (connectivityRepository.checkHealth() is Result.Success) request() else SERVER_DOWN

    override suspend fun renewSession(): SessionRenewal {
        if (tokenStorage.getOfflineMode() == true || tokenStorage.getToken() != null) return SessionRenewal.NotNeeded
        val userId = tokenStorage.getUserId() ?: return SessionRenewal.NotNeeded
        // First, so a restarted app stays view only until the server is really back.
        if (connectivityRepository.checkHealth() !is Result.Success) return SessionRenewal.Postponed(SERVER_DOWN.error)

        val signIn = signInMutex.withLock {
            if (tokenStorage.getUserId() != userId) return SessionRenewal.NotNeeded
            // An earlier request, whose caller was cancelled, got the session meanwhile.
            if (tokenStorage.getToken() != null) return SessionRenewal.Renewed
            // Nothing in memory: the system restarted the app since.
            viewOnlySignIn?.takeIf { it.userId == userId } ?: return SessionRenewal.SignInNeeded
        }
        return withContext(NonCancellable) { requestSession(signIn) }
    }

    private suspend fun requestSession(signIn: ViewOnlySignIn): SessionRenewal {
        val userId = signIn.userId
        val answer = startSession(userId, signIn.pinHash)
        if (answer is Result.Error && answer.error !in SIGN_IN_REFUSED_ERRORS) return SessionRenewal.Postponed(answer.error)

        val isStillWanted = signInMutex.withLock {
            val isCurrent = viewOnlySignIn === signIn
            if (isCurrent) {
                if (answer is Result.Success) tokenStorage.saveSession(UserSession(answer.data.sessionToken, userId))
                viewOnlySignIn = null
            }
            isCurrent
        }
        return when (answer) {
            is Result.Success -> {
                if (!isStillWanted) {
                    endServerSession(answer.data.sessionToken)
                    val hasSession = tokenStorage.getSession()?.userId == userId
                    return if (hasSession) SessionRenewal.Renewed else SessionRenewal.NotNeeded
                }
                logger.i { "User $userId has a server session again" }
                SessionRenewal.Renewed
            }
            is Result.Error -> {
                logger.w { "Server refused the saved sign-in of user $userId: ${answer.error}" }
                savedSignIns.forget(userId)
                if (isStillWanted) SessionRenewal.SignInNeeded else SessionRenewal.NotNeeded
            }
        }
    }

    override suspend fun getCurrentUser(): Result<User, DataError.Network> {
        val userId = tokenStorage.getUserId() ?: return Result.Error(DataError.Network.UNAUTHORIZED)
        logger.d { "Fetching current user profile: $userId" }
        if (tokenStorage.getOfflineMode() == true) {
            return getUser(userId)
        }
        return askServer { pairingDataSource.getUser(userId) }
            .onSuccess { user -> userDao.saveServerUser(user.toEntity()) }
            .orSaved("user $userId") { getSavedUser(userId) }
    }

    private suspend fun getSavedUser(userId: String): User? {
        val familyId = tokenStorage.getFamilyId()
        return userDao.getUserById(userId)?.takeIf { it.familyId == familyId }?.toUser()
    }

    /**
     * Paired mode keeps a Room copy of the users so the dashboard can open from saved data while the
     * server is down. The saved members of the family are replaced as a whole, so removed members go.
     */
    private suspend fun saveFamilyMembers(familyId: String, members: List<User>) {
        val ownMembers = members.filter { it.familyId == familyId }
        if (ownMembers.isEmpty()) return
        userDao.replaceFamilyUsers(familyId, ownMembers.map { it.toEntity() })
    }

    /**
     * When the server cannot be reached (connection refused, timeout, no network), returns the saved
     * Room copy instead of the error. Other errors (e.g. UNAUTHORIZED, NOT_FOUND) and a missing saved
     * copy keep the original error, so revoked sessions and first launches still fail.
     */
    private suspend fun <T> Result<T, DataError.Network>.orSaved(
        what: String,
        saved: suspend () -> T?,
    ): Result<T, DataError.Network> {
        val error = (this as? Result.Error)?.error ?: return this
        if (error !in SERVER_UNREACHABLE_ERRORS) return this
        val savedValue = saved() ?: return this
        logger.w { "Server unreachable ($error); using saved $what" }
        return Result.Success(savedValue)
    }

    private companion object {
        val LOGOUT_TIMEOUT = 3.seconds
        /** Shorter than a connection attempt: someone waits for the answer to their PIN. */
        val RECHECK_TIMEOUT = 3.seconds
        val SERVER_DOWN = Result.Error(DataError.Network.SERVICE_UNAVAILABLE)
        val SERVER_UNREACHABLE_ERRORS = setOf(
            DataError.Network.NO_INTERNET,
            DataError.Network.REQUEST_TIMEOUT,
            DataError.Network.SERVICE_UNAVAILABLE,
        )
        /** PIN changed, PIN now required, member removed. */
        val SIGN_IN_REFUSED_ERRORS = setOf(
            DataError.Network.UNAUTHORIZED,
            DataError.Network.FORBIDDEN,
            DataError.Network.NOT_FOUND,
        )
    }
}

fun User.toEntity(): UserEntity = UserEntity(
    id = id,
    familyId = familyId,
    name = nickname,
    role = role.name,
    pin = null,
    requiresPin = requiresPin,
    profilePicture = profilePicture
)

fun UserEntity.toUser(): User = User(
    id = id,
    familyId = familyId,
    nickname = name,
    role = UserRole.valueOf(role),
    requiresPin = requiresPin,
    profilePicture = profilePicture
)

fun FamilyEntity.toDomain(): Family = Family(
    id = id,
    name = name
)
