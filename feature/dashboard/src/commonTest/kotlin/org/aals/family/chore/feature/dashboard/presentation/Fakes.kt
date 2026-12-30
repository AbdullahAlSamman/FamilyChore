package org.aals.family.chore.feature.dashboard.presentation

import assertk.Assert
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.domain.usecase.SyncFamilyUseCase
import org.aals.family.chore.core.presentation.UiText
import org.jetbrains.compose.resources.StringResource
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.InviteStatus
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.model.SessionRenewal
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider

/** Stands at [staticTime]; with [virtualTime] it also moves on with the test scheduler, so waits for a time end. */
class FakeTimeProvider(staticTime: Long = 0L, private val virtualTime: () -> Long = { 0L }) : TimeProvider {
    private var setAt = virtualTime()
    var staticTime: Long = staticTime
        set(value) {
            field = value
            setAt = virtualTime()
        }

    override fun now(): Long = staticTime + virtualTime() - setAt
}

class FakeAuthRepository : AuthRepository {
    var currentUser: User? = null
    var familyMembers = mutableListOf<User>()
    var nextError: DataError.Network? = null
    var nextPairingToken: String = "token123"
    val setupPinCalls = mutableListOf<Pair<String, String>>()
    val updatePinRequirementCalls = mutableListOf<Pair<String, Boolean>>()
    /** When set, [setupPin] suspends until completed. */
    var setupPinGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    var setupPinResult: Result<Unit, DataError.Network> = Result.Success(Unit)
    
    override suspend fun createFamily(familyName: String, parentNickname: String, pin: String): Result<User, DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
    override suspend fun getFamilies(): Result<List<Family>, DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
    /** Codes [getInviteStatus] was asked about. */
    val inviteChecks = mutableListOf<String>()
    /** Null: never answers, else an open invite is checked forever and `runTest` does not end. Close the QR in tests that set it. */
    var inviteAnswer: Result<InviteStatus, DataError.Network>? = null
    override suspend fun getInviteStatus(familyId: String, pairingToken: String): Result<InviteStatus, DataError.Network> {
        inviteChecks += pairingToken
        return inviteAnswer ?: awaitCancellation()
    }
    override suspend fun generatePairingToken(familyId: String): Result<String, DataError.Network> {
        return nextError?.let { Result.Error(it) } ?: Result.Success(nextPairingToken)
    }
    override suspend fun getPairingUsers(pairingToken: String): Result<List<User>, DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
    /** When set, [getFamilyMembers] fails with it. */
    var membersError: DataError.Network? = null
    var savedMembers = emptyList<User>()
    override suspend fun getFamilyMembers(familyId: String): Result<List<User>, DataError.Network> {
        membersError?.let { return Result.Error(it) }
        memberPulls++
        observedMembers.value = familyMembers.toList() // the real one saves them in Room
        return Result.Success(familyMembers)
    }
    var memberPulls = 0
    private val observedMembers = MutableStateFlow<List<User>>(emptyList())
    override fun observeFamilyMembers(familyId: String): Flow<List<User>> = observedMembers
    override suspend fun getSavedFamilyMembers(familyId: String): List<User> = savedMembers
    override suspend fun confirmPairing(pairingToken: String, userId: String): Result<User, DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
    override suspend fun setupPin(userId: String, pin: String): Result<Unit, DataError.Network> {
        setupPinCalls.add(userId to pin)
        setupPinGate?.await()
        return setupPinResult
    }
    override suspend fun verifyPin(userId: String, pin: String): Result<Unit, DataError.Network> = Result.Error(DataError.Network.UNKNOWN)

    override suspend fun addFamilyMember(
        familyId: String,
        nickname: String,
        role: UserRole,
        pin: String?,
        requiresPin: Boolean
    ): Result<User, DataError.Network> {
        return nextError?.let { Result.Error(it) } ?: run {
            val user = User("new", familyId, nickname, role, 0, requiresPin)
            familyMembers.add(user)
            Result.Success(user)
        }
    }

    override suspend fun updateUserPinRequirement(
        userId: String,
        requiresPin: Boolean
    ): Result<Unit, DataError.Network> {
        updatePinRequirementCalls.add(userId to requiresPin)
        return Result.Success(Unit)
    }

    override suspend fun selectUser(userId: String): Result<Unit, DataError.Network> = Result.Success(Unit)
    var signOutCalls = 0
    override suspend fun signOut() { signOutCalls++ }
    override suspend fun leaveFamily() = Unit
    var renewals = 0
    var onRenew: suspend () -> SessionRenewal = { SessionRenewal.NotNeeded }
    override suspend fun renewSession(): SessionRenewal {
        renewals++
        return onRenew()
    }

    override suspend fun getUser(userId: String): Result<User, DataError.Network> {
        val user = familyMembers.find { it.id == userId } ?: User(userId, "family1", "User", org.aals.family.chore.core.domain.model.UserRole.CHILD, 0)
        return Result.Success(user)
    }

    /** When set, [getCurrentUser] fails with it (e.g. server down and nothing saved). */
    var currentUserError: DataError.Network? = null
    /** When set, [getCurrentUser] suspends until it completes, keeping the dashboard in Loading. */
    var currentUserGate: CompletableDeferred<Unit>? = null
    var getCurrentUserCalls = 0

    override suspend fun getCurrentUser(): Result<User, DataError.Network> {
        getCurrentUserCalls++
        currentUserGate?.await()
        currentUserError?.let { return Result.Error(it) }
        return currentUser?.let { Result.Success(it) } ?: Result.Error(DataError.Network.UNKNOWN)
    }
}

class FakeTransactionRepository : TransactionRepository {
    var transactions = MutableStateFlow<List<Transaction>>(emptyList())
    val addedTransactions = mutableListOf<Transaction>()
    /** When set, [addTransaction] suspends until completed, so tests can observe the saving state. */
    var addGate: CompletableDeferred<Unit>? = null
    /** When set, the server refuses each entry: an error and one [refused] change. */
    var addError: DataError? = null

    override fun getTransactionsForUser(userId: String): Flow<List<Transaction>> = transactions
    override fun getTransactionsForFamily(familyId: String): Flow<List<Transaction>> = transactions
    var syncCount = 0
    override suspend fun syncTransactions(familyId: String): Result<Unit, DataError> {
        syncCount++
        onSync()
        return Result.Success(Unit)
    }
    /** Runs during each transaction sync, e.g. to make it throw. */
    var onSync: () -> Unit = {}
    /** Emit to simulate a queued transaction the server refused for good. */
    val refused = kotlinx.coroutines.flow.MutableSharedFlow<org.aals.family.chore.core.domain.model.RefusedChange>(extraBufferCapacity = 8)
    override val refusedChanges: Flow<org.aals.family.chore.core.domain.model.RefusedChange> = refused
    /** Chore status each added transaction waits for, by transaction id; absent if none. */
    val awaitedStatuses = mutableMapOf<String, org.aals.family.chore.core.domain.model.ChoreStatusConfirmation>()
    override suspend fun addTransaction(
        transaction: Transaction,
        awaits: org.aals.family.chore.core.domain.model.ChoreStatusConfirmation?
    ): Result<Unit, DataError> {
        addGate?.await()
        addError?.let {
            refused.emit(org.aals.family.chore.core.domain.model.RefusedChange.PointsEntry(transaction.familyId, transaction.amount))
            return Result.Error(it)
        }
        awaits?.let { awaitedStatuses[transaction.id] = it }
        addedTransactions.add(transaction)
        transactions.value = transactions.value + transaction
        return Result.Success(Unit)
    }
}

class FakeBehaviorRepository : BehaviorRepository {
    val behaviors = MutableStateFlow<List<BehaviorItem>>(emptyList())
    var syncCount = 0
    /** When set, every change fails with it. */
    var error: DataError? = null
    var syncError: DataError? = null
    val listStatus = MutableStateFlow(ListStatus.LOADED)

    override fun getBehaviors(familyId: String): Flow<List<BehaviorItem>> = behaviors
    override fun getListStatus(familyId: String): Flow<ListStatus> = listStatus
    override suspend fun syncBehaviors(familyId: String): Result<Unit, DataError> {
        syncCount++
        val isKnown = syncError == null || listStatus.value == ListStatus.LOADED
        listStatus.value = if (isKnown) ListStatus.LOADED else ListStatus.FAILED
        return syncError?.let { Result.Error(it) } ?: Result.Success(Unit)
    }
    /** A known id is a create repeated after a lost answer: refused if another parent changed the behavior since. */
    override suspend fun addBehavior(item: BehaviorItem): Result<Unit, DataError> =
        if (behaviors.value.any { it.id == item.id && it != item }) Result.Error(DataError.Network.CONFLICT)
        else change { list -> list.filter { it.id != item.id } + item }
    override suspend fun updateBehavior(item: BehaviorItem, seen: BehaviorItem): Result<Unit, DataError> =
        if (behaviors.value.any { it.id == item.id && it != seen && it != item }) {
            Result.Error(DataError.Network.CONFLICT)
        } else {
            change { list -> list.map { if (it.id == item.id) item else it } }
        }
    override suspend fun removeBehavior(familyId: String, behaviorId: String): Result<Unit, DataError> =
        change { list -> list.filter { it.id != behaviorId } }

    private fun change(edit: (List<BehaviorItem>) -> List<BehaviorItem>): Result<Unit, DataError> {
        error?.let { return Result.Error(it) }
        behaviors.value = edit(behaviors.value)
        return Result.Success(Unit)
    }
}

class FakeRewardRepository : RewardRepository {
    val rewards = MutableStateFlow<List<Reward>>(emptyList())
    val requests = MutableStateFlow<List<RewardRequest>>(emptyList())
    val listStatus = MutableStateFlow(ListStatus.LOADED)
    var syncCount = 0
    var syncError: DataError? = null
    /** When set, every change of a reward fails with it. */
    var error: DataError? = null
    /** When set, every change of a request fails with it. */
    var requestError: RewardRequestError? = null
    /** When set, changes of requests suspend until completed. */
    var gate: CompletableDeferred<Unit>? = null
    /** Request ids asked with, and decisions as `status id actor`. */
    val calls = mutableListOf<String>()

    override fun getRewards(familyId: String): Flow<List<Reward>> = rewards
    override fun getRequestsForFamily(familyId: String): Flow<List<RewardRequest>> = requests
    override fun getRequestsForUser(familyId: String, userId: String): Flow<List<RewardRequest>> =
        requests.map { list -> list.filter { it.userId == userId } }
    override fun getListStatus(familyId: String): Flow<ListStatus> = listStatus
    override suspend fun syncRewards(familyId: String): EmptyResult<DataError> {
        syncCount++
        val isKnown = syncError == null || listStatus.value == ListStatus.LOADED
        listStatus.value = if (isKnown) ListStatus.LOADED else ListStatus.FAILED
        return syncError?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    /** A known id is a create repeated after a lost answer: refused if another parent changed the reward since. */
    override suspend fun addReward(reward: Reward): EmptyResult<DataError> =
        if (rewards.value.any { it.id == reward.id && it != reward }) Result.Error(DataError.Network.CONFLICT)
        else change { list -> list.filter { it.id != reward.id } + reward }
    override suspend fun updateReward(reward: Reward, seen: Reward): EmptyResult<DataError> =
        if (rewards.value.any { it.id == reward.id && it != seen }) Result.Error(DataError.Network.CONFLICT)
        else change { list -> list.map { if (it.id == reward.id) reward else it } }
    override suspend fun removeReward(familyId: String, rewardId: String) = change { list -> list.filter { it.id != rewardId } }

    private fun change(edit: (List<Reward>) -> List<Reward>): EmptyResult<DataError> {
        error?.let { return Result.Error(it) }
        rewards.value = edit(rewards.value)
        return Result.Success(Unit)
    }

    override suspend fun requestReward(requestId: String, reward: Reward, userId: String): EmptyResult<RewardRequestError> {
        calls += requestId
        gate?.await()
        requestError?.let { return Result.Error(it) }
        requests.value += RewardRequest(
            requestId, reward.familyId, reward.id, userId, reward.title, reward.pointCost, reward.iconName, createdAt = 1L
        )
        return Result.Success(Unit)
    }
    override suspend fun cancelRequest(request: RewardRequest) = close(request, RewardRequestStatus.CANCELLED, request.userId)
    override suspend fun approveRequest(request: RewardRequest, parentId: String) = close(request, RewardRequestStatus.APPROVED, parentId)
    override suspend fun declineRequest(request: RewardRequest, parentId: String) = close(request, RewardRequestStatus.DECLINED, parentId)

    private suspend fun close(request: RewardRequest, status: RewardRequestStatus, actorId: String): EmptyResult<RewardRequestError> {
        calls += "$status ${request.id} $actorId"
        gate?.await()
        requestError?.let { return Result.Error(it) }
        requests.value = requests.value.map { if (it.id == request.id) it.copy(status = status, decidedBy = actorId, decidedAt = 2L) else it }
        return Result.Success(Unit)
    }
}

class FakeChoreRepository : ChoreRepository {
    var chores = MutableStateFlow<List<Chore>>(emptyList())
    val createdChores = mutableListOf<Chore>()

    override fun getChoresForFamily(familyId: String): Flow<List<Chore>> = chores
    override fun getChoresForUser(userId: String): Flow<List<Chore>> = chores
    /** When set, creates fail with this error and nothing is stored. */
    var createError: DataError? = null
    /** When set, [createChore] suspends until completed, so tests can observe the saving state. */
    var createGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        createGate?.await()
        createError?.let { return Result.Error(it) }
        createdChores.add(chore)
        chores.value = chores.value + chore
        return Result.Success(Unit)
    }
    /** When set, status changes fail with this error and the chore keeps its status (as the real repository's undo does). */
    var updateStatusError: DataError? = null
    override suspend fun updateChoreStatus(familyId: String, choreId: String, newStatus: ChoreStatus, adminId: String?): Result<Unit, DataError> {
        updateStatusError?.let { return Result.Error(it) }
        val updated = chores.value.map { if (it.id == choreId) it.copy(status = newStatus) else it }
        chores.value = updated
        return Result.Success(Unit)
    }
    var syncCount = 0
    /** Runs during each chore sync, e.g. to keep it waiting for a picture. */
    var onSync: suspend () -> Unit = {}
    var syncError: DataError? = null
    override suspend fun syncChores(familyId: String): Result<Unit, DataError> {
        syncCount++
        onSync()
        return syncError?.let { Result.Error(it) } ?: Result.Success(Unit)
    }
    /** Emit to simulate a queued chore change the server refused for good. */
    val refused = kotlinx.coroutines.flow.MutableSharedFlow<org.aals.family.chore.core.domain.model.RefusedChange>(extraBufferCapacity = 8)
    override val refusedChanges: Flow<org.aals.family.chore.core.domain.model.RefusedChange> = refused
    /** Stream returned by [observeRemoteChanges]; set a throwing flow to simulate a dropped socket. */
    var remoteChanges: Flow<RemoteChange> = emptyFlow()
    override fun observeRemoteChanges(familyId: String): Flow<RemoteChange> = remoteChanges
    var uploadProofResult: Result<String, DataError> = Result.Success("fileId")
    /** When set, [uploadPhotoProof] suspends until completed, so tests can observe the in-flight state. */
    var uploadGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun uploadPhotoProof(familyId: String, choreId: String, fileName: String, photoBytes: ByteArray): Result<String, DataError> {
        uploadGate?.await()
        return uploadProofResult
    }
    val downloadedProofs = mutableListOf<String>()
    /** File ids whose download fails. */
    val failingProofs = mutableSetOf<String>()
    override suspend fun downloadPhotoProof(familyId: String, choreId: String, proofFileId: String): Result<ByteArray, DataError> {
        downloadedProofs += proofFileId
        return if (proofFileId in failingProofs) Result.Error(DataError.Network.NOT_FOUND) else Result.Success(byteArrayOf(1, 2, 3))
    }

    override suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> {
        val updated = chores.value.map { if (it.id == choreId) it.copy(iconName = "/fake/path/for/$choreId.jpg") else it }
        chores.value = updated
        return Result.Success(Unit)
    }

    var savePresetError: DataError? = null
    override suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> {
        savePresetError?.let { return Result.Error(it) }
        val updated = chores.value.map { if (it.id == choreId) it.copy(iconName = "bundled:$presetKey") else it }
        chores.value = updated
        return Result.Success(Unit)
    }


    override suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError> = Result.Success("/temp/fake_chore.jpg")
    val clearedTempImages = mutableListOf<String>()
    override suspend fun clearTempChoreImage(filePath: String) {
        clearedTempImages += filePath
    }
    val savedImagePaths = mutableListOf<Pair<String, String>>()
    override suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> {
        savedImagePaths += choreId to filePath
        val updated = chores.value.map { if (it.id == choreId) it.copy(iconName = "/fake/path/for/$choreId.jpg") else it }
        chores.value = updated
        return Result.Success(Unit)
    }
}

class FakeConnectivityRepository : ConnectivityRepository {
    override val isServerReachable = MutableStateFlow(true)
    var healthChecks = 0
    override suspend fun checkHealth(): Result<Unit, DataError.Network> {
        healthChecks++
        return Result.Success(Unit)
    }
}

class FakeTokenStorage : org.aals.family.chore.core.domain.repository.TokenStorage {
    override val token = MutableStateFlow<String?>(null)
    override val familyId = MutableStateFlow<String?>(null)
    override val userId = MutableStateFlow<String?>(null)
    override val isOfflineMode = MutableStateFlow<Boolean?>(null)
    override val serverUrl = MutableStateFlow<String?>(null)
    override val serverName = MutableStateFlow<String?>(null)
    override val language = MutableStateFlow<String?>(null)
    override val lastSyncedAt = MutableStateFlow<Long?>(null)
    override val isViewOnly = MutableStateFlow(false)

    override suspend fun setOfflineMode(enabled: Boolean?) { this.isOfflineMode.value = enabled }
    override suspend fun getOfflineMode(): Boolean? = isOfflineMode.value
    override suspend fun saveToken(token: String) { this.token.value = token }
    override suspend fun getToken(): String? = token.value
    var deviceToken: String? = null
    override suspend fun saveSession(session: org.aals.family.chore.core.domain.model.UserSession) {
        saveToken(session.token)
        saveUserId(session.userId)
    }
    override suspend fun getSession(): org.aals.family.chore.core.domain.model.UserSession? {
        return org.aals.family.chore.core.domain.model.UserSession(getToken() ?: return null, getUserId() ?: return null)
    }
    override suspend fun saveViewOnlyUser(userId: String) {
        token.value = null
        saveUserId(userId)
    }
    override suspend fun saveDeviceToken(token: String) { deviceToken = token }
    override suspend fun getDeviceToken(): String? = deviceToken
    override suspend fun saveFamilyId(familyId: String) { this.familyId.value = familyId }
    override suspend fun getFamilyId(): String? = familyId.value
    override suspend fun saveUserId(userId: String) { this.userId.value = userId }
    override suspend fun getUserId(): String? = userId.value
    override suspend fun saveServerUrl(url: String) {
        serverUrl.value = url
        storedServerId = null
    }
    var storedServerId: String? = null
    override suspend fun getServerId(): String? = storedServerId
    override suspend fun learnServerId(url: String, serverId: String) {
        if (getServerUrl() == url && storedServerId == null) storedServerId = serverId
    }
    override suspend fun moveServer(serverId: String, url: String): Boolean {
        if (storedServerId != serverId) return false
        serverUrl.value = url
        return true
    }
    override suspend fun getServerUrl(): String? = serverUrl.value
    override suspend fun saveServerName(name: String?) { this.serverName.value = name }
    override suspend fun getServerName(): String? = serverName.value
    override suspend fun saveLanguage(languageCode: String) { this.language.value = languageCode }
    override suspend fun getLanguage(): String? = language.value
    override suspend fun saveLastSyncedAt(epochMillis: Long) { lastSyncedAt.value = epochMillis }
    override suspend fun clear() {
        token.value = null
        deviceToken = null
        familyId.value = null
        userId.value = null
        serverUrl.value = null
        serverName.value = null
        language.value = null
    }
    override suspend fun clearAuth() {
        token.value = null
        userId.value = null
    }
    override suspend fun clearPairing() {
        clearAuth()
        deviceToken = null
        familyId.value = null
        lastSyncedAt.value = null
    }
}

/** Asserts the event is a [DashboardEvent.ShowMessage] with the string resource [expected]. */
fun Assert<DashboardEvent>.isMessage(expected: StringResource) = given { event ->
    val message = (event as? DashboardEvent.ShowMessage)?.message as? UiText.StringResource
    assertThat(message?.id).isEqualTo(expected)
}

fun syncFamilyUseCase(
    chores: ChoreRepository,
    transactions: TransactionRepository,
    behaviors: BehaviorRepository,
    rewards: RewardRepository,
    auth: AuthRepository,
    tokens: org.aals.family.chore.core.domain.repository.TokenStorage,
) = SyncFamilyUseCase(chores, transactions, behaviors, rewards, auth, tokens, Logger.withTag("SyncFamilyUseCase"))
