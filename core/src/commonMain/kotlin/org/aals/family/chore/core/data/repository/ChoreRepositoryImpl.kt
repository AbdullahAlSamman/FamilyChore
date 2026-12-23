package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.ChoreProofFiles
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.remote.ChoreSyncMessage
import org.aals.family.chore.core.data.remote.UnknownStatusChore
import org.aals.family.chore.core.data.mapper.decodeProofs
import org.aals.family.chore.core.data.mapper.encodeProofs
import org.aals.family.chore.core.data.mapper.toDomain
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.ChoreProofDto
import org.aals.family.chore.core.data.remote.dto.CreateChoreRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.RemoteChange
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.UserSession
import org.aals.family.chore.core.domain.model.proofSubmissions
import org.aals.family.chore.core.domain.repository.ChoreImageRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.ConnectivityRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import org.aals.family.chore.core.domain.util.localIsoDayOfWeek
import org.aals.family.chore.core.domain.util.localMinutesOfDay
import org.aals.family.chore.core.domain.util.map
import org.aals.family.chore.core.domain.util.onSuccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import okio.Path.Companion.toPath
import kotlinx.coroutines.flow.map as flowMap

class ChoreRepositoryImpl(
    private val choreDao: ChoreDao,
    private val choreDataSource: ChoreDataSource,
    private val choreImageRepository: ChoreImageRepository,
    private val proofFiles: ChoreProofFiles,
    private val tokenStorage: TokenStorage,
    private val connectivityRepository: ConnectivityRepository,
    private val timeProvider: TimeProvider,
    private val logger: Logger
) : ChoreRepository {
    override fun getChoresForFamily(familyId: String): Flow<List<Chore>> {
        return choreDao.getChores(familyId).flowMap { entities -> entities.mapNotNull { it.toKnownChore() } }
    }

    override fun getChoresForUser(userId: String): Flow<List<Chore>> {
        return choreDao.getChoresForUser(userId).flowMap { entities -> entities.mapNotNull { it.toKnownChore() } }
    }

    private val syncMutex = Mutex()
    // A channel, not a SharedFlow, so a background-sync refusal waits for a collector.
    private val _refusedChanges = Channel<RefusedChange>(REFUSED_BUFFER, BufferOverflow.DROP_OLDEST)
    override val refusedChanges: Flow<RefusedChange> = _refusedChanges.receiveAsFlow()

    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        logger.d { "Creating chore: ${chore.name}" }
        if (tokenStorage.getOfflineMode() == true) {
            choreDao.upsertChore(chore.toEntity())
            return Result.Success(Unit)
        }
        return syncMutex.withLock {
            // Queued first, so a crash or lost response leaves it for the next sync.
            val queued = chore.toEntity().copy(syncState = SyncState.PENDING_CREATE.name)
            choreDao.upsertChore(queued)
            // Signed out meanwhile: waits for its user.
            val session = tokenStorage.sessionFor(queued.createdBy) ?: return@withLock Result.Success(Unit)
            // The caller shows the returned error, so a refusal is not reported a second time.
            when (val outcome = pushCreate(queued, session, reportRefused = false)) {
                is PushOutcome.Refused -> Result.Error(outcome.error)
                else -> Result.Success(Unit)
            }
        }
    }

    override suspend fun updateChoreStatus(
        familyId: String,
        choreId: String,
        newStatus: ChoreStatus,
        adminId: String?
    ): Result<Unit, DataError> {
        logger.d { "Updating chore status: $choreId to $newStatus" }
        val now = timeProvider.now()

        if (tokenStorage.getOfflineMode() == true) {
            syncMutex.withLock {
                choreDao.getChoreById(choreId, familyId)?.let { choreDao.upsertChore(it.withLocalStatus(newStatus, now)) }
            }
            return Result.Success(Unit)
        }

        return syncMutex.withLock {
            val session = tokenStorage.sessionFor(adminId)
            var currentChore = choreDao.getChoreById(choreId, familyId)
                ?: return@withLock if (session == null) {
                    Result.Error(DataError.Network.UNAUTHORIZED)
                } else {
                    sendStatus(session, familyId, choreId, newStatus, adminId, now)
                }

            // Send this chore's queued changes first to keep server order.
            if (session != null && currentChore.syncState != SyncState.SYNCED.name) {
                // Report a refused create only for the system; users get the NOT_FOUND message.
                val outcome = pushPendingChore(currentChore, newStatus, session, reportRefusedCreate = adminId == SYSTEM_ACTOR_ID)
                // Gone if the create was refused; server status again if a status was refused.
                currentChore = choreDao.getChoreById(choreId, familyId)
                    ?: return@withLock Result.Error(DataError.Network.NOT_FOUND)
                if (outcome is PushOutcome.Queued) {
                    // Still unreachable: this status replaces the queued one.
                    choreDao.upsertChore(currentChore.withQueuedStatus(newStatus, adminId, now))
                    return@withLock Result.Success(Unit)
                }
            }

            // Optimistic update, queued until the server confirms it.
            val queued = currentChore.withQueuedStatus(newStatus, adminId, now)
            choreDao.upsertChore(queued)
            if (session == null) {
                logger.i { "Status $newStatus of chore $choreId waits for its user to sign in" }
                return@withLock Result.Success(Unit)
            }

            val result = deliverStatus(queued, session)
            when {
                result is Result.Success -> {
                    choreDao.upsertChore(queued.synced())
                    Result.Success(Unit)
                }
                result is Result.Error && result.error.isServerRejection() -> {
                    // Refused: restore, except a system 404 change (kept so auto-reject stops resending it daily).
                    val keepSystemChangeToLocalOnlyChore =
                        adminId == SYSTEM_ACTOR_ID && result.error == DataError.Network.NOT_FOUND
                    if (keepSystemChangeToLocalOnlyChore) {
                        choreDao.upsertChore(queued.synced())
                    } else {
                        val restored = restoreConfirmedStatus(queued)
                        logger.w { "Server refused status $newStatus for chore $choreId (${result.error}); back to $restored" }
                    }
                    result
                }
                else -> {
                    // No connection or 5xx: stays queued; resending a status is safe.
                    logger.w { "Status $newStatus for chore $choreId queued: ${(result as Result.Error).error}" }
                    Result.Success(Unit)
                }
            }
        }
    }

    override suspend fun syncChores(familyId: String): Result<Unit, DataError> {
        logger.d { "Syncing chores for family: $familyId" }
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }
        val missingPictures = mutableListOf<MissingPicture>()
        val result = syncMutex.withLock {
            // The server gives family data only to a signed-in user; the Android worker also runs without one.
            val session = tokenStorage.getSession()
            if (session == null) {
                logger.i { "No one signed in; chores of family $familyId sync after the next sign-in" }
                return@withLock Result.Success(Unit)
            }
            if (pushPendingChores(familyId, session)) pushUnsentPictures(familyId, session)
            choreDataSource.getChores(familyId)
                .onSuccess { pulled ->
                    pulled.chores.forEach { dto -> upsertRemote(familyId, dto)?.let { missingPictures += it } }
                    pulled.unknownStatus.forEach { hideUnknownStatus(it) }
                    tokenStorage.saveLastSyncedAt(timeProvider.now())
                }
                .map { Unit }
        }
        downloadPictures(missingPictures)
        return result
    }

    /**
     * Sends the signed-in user's queued creates, then their queued status changes, oldest first; other
     * users' changes wait (see [sessionFor]). False if it stopped early. Caller holds [syncMutex].
     */
    private suspend fun pushPendingChores(familyId: String, session: UserSession): Boolean {
        val pending = choreDao.getPendingChores(familyId).filterNot { dropIfDeviceMade(it) }
        if (pending.isEmpty()) return true
        val actor = session.userId
        logger.i { "Sending queued chore changes of user $actor for family $familyId (${pending.size} queued)" }
        // Stop at the first unsent change: keeps order, avoids repeated timeouts.
        for (entity in pending.filter { it.syncState == SyncState.PENDING_CREATE.name && it.createdBy == actor }) {
            if (pushCreate(entity, session) == PushOutcome.Queued) return false
        }
        val updates = choreDao.getPendingChores(familyId)
            .filter { it.syncState == SyncState.PENDING_UPDATE.name && it.pendingAdminId == actor }
            .sortedBy { it.pendingActionAt ?: it.updatedAt }
        for (entity in updates) {
            if (pushStatus(entity, session) == PushOutcome.Queued) return false
        }
        return true
    }

    /** Uploads pictures an earlier attempt could not. Caller holds [syncMutex]. */
    private suspend fun pushUnsentPictures(familyId: String, session: UserSession) {
        for (entity in choreDao.getChoresWithUnsentPicture(familyId)) {
            val result = pushUnsentPicture(entity, session)
            if (result is Result.Error && result.error in PICTURE_REFUSED_ERRORS && entity.unsentPicture?.startsWith(BUNDLED_PREFIX) == true) {
                _refusedChanges.trySend(RefusedChange.ChorePicture(entity.familyId, entity.name))
            }
            // A child's session may not upload: the picture waits for a parent.
            if (result is Result.Error && (result.error in UNREACHABLE_ERRORS || result.error == DataError.Network.FORBIDDEN)) return
        }
    }

    /** Sends a chore's new picture or preset; it stays marked unless the server has it or will never take it. */
    private suspend fun pushUnsentPicture(entity: ChoreEntity, session: UserSession): EmptyResult<DataError> {
        val picture = entity.unsentPicture ?: return Result.Success(Unit)
        val result = if (picture.startsWith(BUNDLED_PREFIX)) {
            choreImageRepository.sendPreset(entity.familyId, entity.id, picture, session.token)
        } else {
            choreImageRepository.uploadSavedPicture(entity.familyId, entity.id, picture, session.token)
        }
        if (result is Result.Error && result.error !in PICTURE_REFUSED_ERRORS) {
            logger.w { "New picture of chore ${entity.id} not sent yet: ${result.error}" }
            return result
        }
        if (result is Result.Error) logger.w { "New picture of chore ${entity.id} refused (${result.error}); the server keeps the old one" }
        choreDao.clearUnsentPicture(entity.id, entity.familyId)
        return result
    }

    /**
     * Drops, unreported, a change the device made for itself before T40 (a generated instance or a
     * system/unattributed status); the server's chore job makes these now. Returns true if dropped.
     */
    private suspend fun dropIfDeviceMade(entity: ChoreEntity): Boolean {
        when {
            entity.syncState == SyncState.PENDING_CREATE.name && entity.parentChoreId != null -> {
                logger.i { "Dropping device-generated chore instance ${entity.id}; the server creates instances" }
                choreDao.deleteChore(entity.id, entity.familyId)
            }
            entity.syncState == SyncState.PENDING_UPDATE.name &&
                (entity.pendingAdminId == null || entity.pendingAdminId == SYSTEM_ACTOR_ID) -> {
                logger.i { "Dropping unattributed queued status ${entity.status} of chore ${entity.id}" }
                choreDao.upsertChore(entity.copy(status = entity.confirmedStatus ?: entity.status).synced())
            }
            else -> return false
        }
        return true
    }

    /**
     * Sends one chore's queued create, then its status change, before [newStatus]. Another user's create
     * waits (Queued); another user's status is replaced by the new one, except a submission being approved:
     * it stays in the row and [deliverStatus] sends it before the approval. Caller holds [syncMutex].
     */
    private suspend fun pushPendingChore(
        entity: ChoreEntity,
        newStatus: ChoreStatus,
        session: UserSession,
        reportRefusedCreate: Boolean
    ): PushOutcome {
        if (dropIfDeviceMade(entity)) return PushOutcome.Pushed
        val actor = session.userId
        if (entity.syncState == SyncState.PENDING_CREATE.name) {
            if (entity.createdBy != actor) return PushOutcome.Queued
            val created = pushCreate(entity, session, reportRefusedCreate)
            if (created != PushOutcome.Pushed) return created
        }
        val afterCreate = choreDao.getChoreById(entity.id, entity.familyId) ?: return PushOutcome.Pushed
        if (afterCreate.syncState != SyncState.PENDING_UPDATE.name) return PushOutcome.Pushed
        if (dropIfDeviceMade(afterCreate)) return PushOutcome.Pushed
        if (afterCreate.pendingAdminId != actor) {
            if (newStatus == ChoreStatus.APPROVED && afterCreate.holdsSubmission()) return PushOutcome.Pushed
            logger.i { "Queued status ${afterCreate.status} of chore ${entity.id} by ${afterCreate.pendingAdminId} replaced by $actor's change" }
            choreDao.upsertChore(afterCreate.copy(status = afterCreate.confirmedStatus ?: afterCreate.status).synced())
            return PushOutcome.Pushed
        }
        return pushStatus(afterCreate, session)
    }

    /** Sends a queued create and its picture; a refused create is deleted and reported. Caller holds [syncMutex]. */
    private suspend fun pushCreate(entity: ChoreEntity, session: UserSession, reportRefused: Boolean = true): PushOutcome {
        return when (val result = choreDataSource.createChore(entity.toCreateRequest(), session.token)) {
            is Result.Success -> {
                // Re-read: the picture may be saved after this row was loaded.
                val local = choreDao.getChoreById(entity.id, entity.familyId) ?: entity
                val dto = result.data
                if (pushPicture(local, session) == PushOutcome.Queued) return PushOutcome.Queued
                // Changed after a create whose answer was lost: stays marked for pushUnsentPictures.
                val presetUnsent = local.iconName?.startsWith(BUNDLED_PREFIX) == true &&
                    local.unsentPicture == local.iconName && local.iconName != dto.iconName
                val sent = if (presetUnsent) local else local.copy(unsentPicture = null)
                if (local.pendingActionAt != null && dto.status.name != local.status) {
                    // A status change made before the create still has to be sent.
                    choreDao.upsertChore(
                        sent.copy(syncState = SyncState.PENDING_UPDATE.name, confirmedStatus = dto.status.name)
                    )
                } else {
                    writeRemote(entity.familyId, dto, sent)
                }
                PushOutcome.Pushed
            }
            is Result.Error -> if (result.error.isServerRejection()) {
                logger.w { "Server refused queued chore ${entity.id} '${entity.name}' (${result.error}); removing it from this device" }
                choreDao.deleteChore(entity.id, entity.familyId)
                if (reportRefused) _refusedChanges.trySend(RefusedChange.ChoreCreate(entity.familyId, entity.name))
                PushOutcome.Refused(result.error)
            } else {
                logger.w { "Queued chore ${entity.id} not sent yet: ${result.error}" }
                PushOutcome.Queued
            }
        }
    }

    /** Uploads a just-created chore's device picture; only temporary failures keep it queued. */
    private suspend fun pushPicture(entity: ChoreEntity, session: UserSession): PushOutcome {
        val path = entity.iconName?.takeIf(::isLocalPicturePath) ?: return PushOutcome.Pushed
        val result = choreImageRepository.uploadSavedPicture(entity.familyId, entity.id, path, session.token)
        if (result is Result.Error) {
            val error = result.error
            if (error in PICTURE_RETRY_ERRORS) {
                logger.w { "Picture of queued chore ${entity.id} not sent yet: $error" }
                return PushOutcome.Queued
            }
            logger.w { "Picture of chore ${entity.id} not sent ($error); the chore is kept without it" }
        }
        return PushOutcome.Pushed
    }

    /** Sends a queued status change with its time; a refused one is reported and undone. Caller holds [syncMutex]. */
    private suspend fun pushStatus(entity: ChoreEntity, session: UserSession): PushOutcome {
        val status = entity.status
        val result = deliverStatus(entity, session)
        return when {
            result is Result.Success -> {
                choreDao.upsertChore(entity.synced())
                PushOutcome.Pushed
            }
            result is Result.Error && result.error.isServerRejection() -> {
                // Restore the server status so held points are cancelled even if the pull fails.
                val restored = restoreConfirmedStatus(entity)
                logger.w { "Server refused queued status $status for chore ${entity.id} (${result.error}); back to $restored" }
                _refusedChanges.trySend(RefusedChange.ChoreStatusChange(entity.familyId, entity.name))
                PushOutcome.Refused(result.error)
            }
            else -> {
                logger.w { "Queued status $status for chore ${entity.id} not sent yet: ${(result as Result.Error).error}" }
                PushOutcome.Queued
            }
        }
    }

    /**
     * Sends a queued status. An approval that replaced an unsent submission sends that submission first, at its
     * own time: the server approves only submitted work. Caller holds [syncMutex].
     */
    private suspend fun deliverStatus(entity: ChoreEntity, session: UserSession): Result<Unit, DataError.Network> {
        val actionAt = entity.pendingActionAt ?: entity.updatedAt
        if (entity.status == ChoreStatus.APPROVED.name && entity.holdsSubmission() && entity.confirmedStatus in OPEN_STATUSES) {
            logger.i { "Sending the queued submission of chore ${entity.id} before its approval by ${entity.pendingAdminId}" }
            val submitted = sendStatus(session, entity.familyId, entity.id, ChoreStatus.PENDING_APPROVAL, entity.pendingAdminId, actionAt)
            when {
                // Saved before the approval, so a lost answer does not submit an approved chore again.
                submitted is Result.Success ->
                    choreDao.upsertChore(entity.copy(confirmedStatus = ChoreStatus.PENDING_APPROVAL.name))
                // The chore moved on at the server: let it judge the approval itself.
                submitted is Result.Error && submitted.error != DataError.Network.CONFLICT -> return submitted
            }
        }
        return sendStatus(session, entity.familyId, entity.id, ChoreStatus.valueOf(entity.status), entity.pendingAdminId, actionAt)
    }

    /** Undoes a refused status: back to what the server last confirmed, which it returns. Caller holds [syncMutex]. */
    private suspend fun restoreConfirmedStatus(entity: ChoreEntity): String {
        val row = choreDao.getChoreById(entity.id, entity.familyId) ?: entity // a sent submission updated the row
        val restored = row.confirmedStatus ?: row.status
        choreDao.upsertChore(row.copy(status = restored).synced())
        return restored
    }

    private suspend fun sendStatus(
        session: UserSession,
        familyId: String,
        choreId: String,
        newStatus: ChoreStatus,
        adminId: String?,
        actionAt: Long
    ): Result<Unit, DataError.Network> = choreDataSource.updateChoreStatus(
        UpdateChoreStatusRequest(
            choreId = choreId,
            familyId = familyId,
            newStatus = newStatus,
            adminId = adminId,
            clientMinutesOfDay = localMinutesOfDay(actionAt),
            clientIsoDayOfWeek = localIsoDayOfWeek(actionAt)
        ),
        session.token
    )

    /**
     * Keeps the chore WebSocket open for as long as it is collected. Never throws: a failed or closed
     * socket is logged, the server health is re-checked (so the UI learns about the outage at once),
     * and the socket is reopened after an exponential backoff ([RECONNECT_INITIAL_DELAY] doubling up to
     * [RECONNECT_MAX_DELAY]). The wait ends early when the server becomes reachable again. Emits
     * [RemoteChange.Subscribed] on every connect, as changes made before it still have to be pulled. Does nothing in offline mode.
     *
     * A socket whose server vanished without closing TCP (sleep, power loss, Wi-Fi switch) can wait
     * forever without an error, so the session is also closed when the health poll sees the server
     * go from reachable to unreachable. The engine heartbeat ([org.aals.family.chore.core.data.remote.HttpClientFactory.WEBSOCKET_PING_INTERVAL])
     * is a second guard on engines that support it.
     */
    override fun observeRemoteChanges(familyId: String): Flow<RemoteChange> = flow {
        if (tokenStorage.getOfflineMode() == true) return@flow
        var failures = 0
        while (true) {
            var failure: Throwable? = null
            var serverLost = false
            emitAll(
                choreDataSource.observeChoreSync(familyId)
                    .flowMap { message ->
                        failures = 0
                        when (message) {
                            is ChoreSyncMessage.ChoreChanged -> {
                                val chore = message.chore
                                val missingPicture = syncMutex.withLock { upsertRemote(chore.familyId, chore) }
                                tokenStorage.saveLastSyncedAt(timeProvider.now())
                                downloadPictures(listOfNotNull(missingPicture))
                                RemoteChange.Chore
                            }
                            is ChoreSyncMessage.ChoreWithUnknownStatus -> {
                                syncMutex.withLock { hideUnknownStatus(message.chore) }
                                RemoteChange.Chore
                            }
                            ChoreSyncMessage.Subscribed -> RemoteChange.Subscribed
                            ChoreSyncMessage.LedgerChanged -> RemoteChange.Ledger
                            ChoreSyncMessage.BehaviorsChanged -> RemoteChange.Behaviors
                            ChoreSyncMessage.MembersChanged -> RemoteChange.Members
                        }
                    }
                    // Only upstream errors: downstream errors and cancellation still propagate.
                    .catch { failure = it }
                    .stopWhen(::serverLostSignal) { serverLost = true }
            )
            failures++
            val wait = reconnectDelay(failures)
            when {
                serverLost -> logger.w { "Server unreachable; closed chore sync socket for family $familyId, reconnecting in $wait" }
                failure != null -> logger.w(failure) { "Chore sync socket for family $familyId failed; reconnecting in $wait" }
                else -> logger.w { "Chore sync socket for family $familyId closed; reconnecting in $wait" }
            }

            val reachable = connectivityRepository.checkHealth() is Result.Success
            if (reachable) {
                delay(wait)
            } else {
                withTimeoutOrNull(wait) { connectivityRepository.isServerReachable.first { it } }
            }
        }
    }

    /**
     * Completes when the health poll sees the server go from reachable to unreachable. A stale
     * `false` at subscription time is skipped, so a socket that just reconnected is not closed at once.
     */
    private suspend fun serverLostSignal() {
        connectivityRepository.isServerReachable.dropWhile { !it }.first { !it }
    }

    /** Upserts a server DTO unless a local change is queued; returns a picture to download. Caller holds [syncMutex]. */
    private suspend fun upsertRemote(familyId: String, dto: ChoreDto): MissingPicture? {
        val local = choreDao.getChoreById(dto.id, familyId)
        if (local != null && local.syncState != SyncState.SYNCED.name) {
            logger.d { "Skipping server copy of chore ${dto.id}: local change still queued (${local.syncState})" }
            return null
        }
        return writeRemote(familyId, dto, local)
    }

    /**
     * Saves a status this app does not know as it is: the chore is hidden, not deleted, and shown again by a newer
     * app or once its status is known. Caller holds [syncMutex].
     */
    private suspend fun hideUnknownStatus(chore: UnknownStatusChore) {
        val local = choreDao.getChoreById(chore.id, chore.familyId)?.takeIf { it.syncState == SyncState.SYNCED.name } ?: return
        logger.w { "Hiding chore ${chore.id}: this app does not know its status ${chore.status}" }
        choreDao.upsertChore(local.copy(status = chore.status))
    }

    private fun ChoreEntity.toKnownChore(): Chore? =
        if (ChoreStatus.entries.any { it.name == status }) toChore() else null

    /** Writes a server DTO; a replaced picture stays visible until the returned one is downloaded. Caller holds [syncMutex]. */
    private suspend fun writeRemote(familyId: String, dto: ChoreDto, local: ChoreEntity?): MissingPicture? {
        val ownPath = local?.iconName.savedPicture()
        val unsent = local?.unsentPicture?.takeIf { it == local.iconName }
            ?.let { if (it.startsWith(BUNDLED_PREFIX)) it else ownPath }
        if (unsent != null) {
            // The server still names the picture this one replaces.
            wantedPictures.remove(dto.id)
            choreDao.upsertChore(dto.toEntity().copy(iconName = unsent, unsentPicture = unsent))
            return null
        }
        val templatePath = dto.parentChoreId?.let { choreDao.getChoreIcon(it, familyId) }.savedPicture()
        val serverPicture = dto.iconName?.takeIf(::isServerPictureName)
        val current = serverPicture?.let { name -> listOfNotNull(ownPath, templatePath).firstOrNull { isCopyOf(it, name) } }
        val icon = when {
            serverPicture != null -> current ?: ownPath ?: serverPicture
            dto.iconName == null -> ownPath ?: templatePath
            else -> dto.iconName
        }
        choreDao.upsertChore(dto.toEntity().copy(iconName = icon))
        if (icon != local?.iconName) deletePictureIfUnused(local?.iconName)
        if (serverPicture == null || current != null) {
            wantedPictures.remove(dto.id)
            return null
        }
        wantedPictures[dto.id] = serverPicture
        return MissingPicture(familyId, dto.id, serverPicture)
    }

    /** Current path of a device picture; null for anything else and for a file that is gone (downloaded again). */
    private suspend fun String?.savedPicture(): String? =
        this?.takeIf(::isLocalPicturePath)?.let { choreImageRepository.findPicture(it) }

    /** By chore id, so a slow download never replaces a newer picture. Guarded by [syncMutex]. */
    private val wantedPictures = mutableMapOf<String, String>()

    /** Call without [syncMutex]: a slow download must not block local changes. A failed one waits for the next pull. */
    private suspend fun downloadPictures(missing: List<MissingPicture>) {
        for ((serverName, chores) in missing.groupBy { it.serverName }) {
            val source = chores.first()
            when (val result = choreImageRepository.downloadPicture(source.familyId, source.choreId, serverName)) {
                is Result.Success -> chores.forEach { showPicture(it, result.data) }
                is Result.Error -> {
                    logger.w { "Picture $serverName of chore ${source.choreId} not downloaded: ${result.error}" }
                    // The others would only wait for the same timeout; any other error is this picture's own.
                    if (result.error in UNREACHABLE_ERRORS) return
                }
            }
        }
    }

    private suspend fun showPicture(picture: MissingPicture, path: String) = syncMutex.withLock {
        if (wantedPictures[picture.choreId] != picture.serverName) return@withLock
        wantedPictures.remove(picture.choreId)
        val replaced = choreDao.getChoreIcon(picture.choreId, picture.familyId)
        choreDao.updateChoreIcon(picture.choreId, picture.familyId, path)
        if (replaced != path) deletePictureIfUnused(replaced)
    }

    /** Deletes a replaced picture's file once no chore shows it, also when the app's folder has moved since. */
    private suspend fun deletePictureIfUnused(iconName: String?) {
        val path = iconName.savedPicture() ?: return
        if (setOf(iconName!!, path).all { choreDao.countChoresWithIcon(it) == 0 }) choreImageRepository.deletePicture(path)
    }

    override suspend fun uploadPhotoProof(
        familyId: String,
        choreId: String,
        fileName: String,
        photoBytes: ByteArray
    ): Result<String, DataError> {
        if (tokenStorage.getOfflineMode() == true) return saveLocalProof(familyId, choreId, fileName, photoBytes)
        return choreDataSource.uploadPhotoProof(
            familyId, choreId, fileName, photoBytes,
            clientMinutesOfDay = localMinutesOfDay(timeProvider.now()),
            clientIsoDayOfWeek = localIsoDayOfWeek(timeProvider.now())
        )
    }

    /** Single-device mode: submits the proof in Room, as the server does for an upload. */
    private suspend fun saveLocalProof(
        familyId: String,
        choreId: String,
        fileName: String,
        photoBytes: ByteArray
    ): Result<String, DataError> = syncMutex.withLock {
        val chore = choreDao.getChoreById(choreId, familyId) ?: return@withLock Result.Error(DataError.Local.NOT_FOUND)
        if (chore.status !in OPEN_STATUSES) {
            logger.w { "Proof for chore $choreId refused: it is ${chore.status}" }
            return@withLock Result.Error(DataError.Network.CONFLICT)
        }
        proofFiles.save(fileName, photoBytes).map {
            val now = timeProvider.now()
            choreDao.upsertChore(
                chore.copy(
                    status = ChoreStatus.PENDING_APPROVAL.name,
                    updatedAt = now,
                    proofFileId = fileName,
                    proofs = encodeProofs(decodeProofs(chore.proofs) + ChoreProofDto(fileId = fileName, uploadedAt = now))
                )
            )
            logger.i { "Proof $fileName of chore $choreId (family $familyId) submitted on this device" }
            fileName
        }
    }

    override suspend fun downloadPhotoProof(
        familyId: String,
        choreId: String,
        proofFileId: String
    ): Result<ByteArray, DataError> {
        if (tokenStorage.getOfflineMode() == true) {
            val chore = choreDao.getChoreById(choreId, familyId)?.toKnownChore()
            // Only files recorded as this chore's proofs, as on the server.
            if (chore == null || chore.proofSubmissions().none { it.fileId == proofFileId }) {
                return Result.Error(DataError.Local.NOT_FOUND)
            }
            return proofFiles.read(proofFileId)
        }
        return choreDataSource.downloadPhotoProof(familyId, choreId, proofFileId)
    }

    override suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> =
        syncMutex.withLock {
            savePicture(familyId, choreId) { awaitsUpload ->
                choreImageRepository.saveCustomPicture(familyId, choreId, imageBytes, awaitsUpload)
            }
        }

    /** Saves a picked picture or preset and sends it. Success also means queued: every sync tries again. Caller holds [syncMutex]. */
    private suspend fun savePicture(
        familyId: String,
        choreId: String,
        save: suspend (awaitsUpload: Boolean) -> EmptyResult<DataError>
    ): EmptyResult<DataError> {
        if (tokenStorage.getOfflineMode() == true) return save(false)
        val saved = save(true)
        if (saved is Result.Error) return saved
        wantedPictures.remove(choreId) // a download still running must not replace it
        val chore = choreDao.getChoreById(choreId, familyId) ?: return Result.Success(Unit)
        // Sent with the queued create, or once a user is signed in.
        if (chore.syncState == SyncState.PENDING_CREATE.name) return Result.Success(Unit)
        val session = tokenStorage.getSession() ?: return Result.Success(Unit)
        val sent = pushUnsentPicture(chore, session)
        return if (sent is Result.Error && sent.error in PICTURE_REFUSED_ERRORS) sent else Result.Success(Unit)
    }

    override suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> =
        syncMutex.withLock {
            val before = choreDao.getChoreById(choreId, familyId)
            val result = savePicture(familyId, choreId) { awaitsUpload ->
                choreImageRepository.savePreset(familyId, choreId, presetKey, awaitsUpload)
            }
            when (result) {
                is Result.Success -> deletePictureIfUnused(before?.iconName)
                is Result.Error -> if (before != null) choreDao.upsertChore(before) // refused: show the previous picture again
            }
            result
        }

    override suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError> =
        choreImageRepository.saveTempImage(imageBytes)

    override suspend fun clearTempChoreImage(filePath: String) =
        choreImageRepository.clearTempImage(filePath)

    override suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> =
        syncMutex.withLock {
            savePicture(familyId, choreId) { awaitsUpload ->
                choreImageRepository.saveCustomPictureFromPath(familyId, choreId, filePath, awaitsUpload)
            }
        }

    companion object {
        /** Max uncollected refusals; beyond this the oldest is dropped and logged. */
        private const val REFUSED_BUFFER = 16

        /** Temporary transfer errors. An upload keeps its create queued; any other error drops the picture. */
        private val PICTURE_RETRY_ERRORS = setOf(
            DataError.Network.NO_INTERNET,
            DataError.Network.REQUEST_TIMEOUT,
            DataError.Network.TOO_MANY_REQUESTS,
            DataError.Network.SERVER_ERROR,
            DataError.Network.SERVICE_UNAVAILABLE,
            DataError.Network.UNAUTHORIZED, // signed out during the sync
        )

        /** No other request would get through now either. */
        private val UNREACHABLE_ERRORS = setOf(
            DataError.Network.NO_INTERNET,
            DataError.Network.REQUEST_TIMEOUT,
            DataError.Network.SERVICE_UNAVAILABLE,
            DataError.Network.UNAUTHORIZED,
        )

        /** Sending the same picture again cannot succeed; the local error is a missing file. */
        private val PICTURE_REFUSED_ERRORS = setOf(
            DataError.Network.BAD_REQUEST,
            DataError.Network.VALIDATION_ERROR,
            DataError.Network.NOT_FOUND,
            DataError.Network.PAYLOAD_TOO_LARGE,
            DataError.Local.UNKNOWN,
        )

        val RECONNECT_INITIAL_DELAY: Duration = 1.seconds
        val RECONNECT_MAX_DELAY: Duration = 30.seconds

        /** Backoff before reconnect attempt [failures] (1-based): 1s, 2s, 4s, ... capped at 30s. */
        fun reconnectDelay(failures: Int): Duration {
            val exponent = (failures - 1).coerceIn(0, 5)
            return (RECONNECT_INITIAL_DELAY * (1 shl exponent)).coerceAtMost(RECONNECT_MAX_DELAY)
        }
    }
}

/**
 * Collects this flow until it ends or [signal] returns, whichever comes first. When [signal] wins,
 * [onStopped] runs and the upstream collection is cancelled; the returned flow then completes normally.
 */
private fun <T> Flow<T>.stopWhen(signal: suspend () -> Unit, onStopped: () -> Unit): Flow<T> {
    val upstream = this
    return channelFlow {
        val session = launch { upstream.collect { send(it) } }
        val watcher = launch {
            signal()
            onStopped()
            session.cancel()
        }
        session.join()
        watcher.cancel()
    }
}

fun ChoreDto.toChore(): Chore = Chore(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    status = status,
    assignedTo = assignedTo,
    createdBy = createdBy,
    createdAt = createdAt,
    updatedAt = updatedAt,
    recurrence = recurrence,
    activeDays = activeDays,
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName,
    parentChoreId = parentChoreId,
    dueDate = dueDate,
    proofFileId = proofFileId,
    proofs = proofs.map { it.toDomain() }
)

fun ChoreDto.toEntity(): ChoreEntity = ChoreEntity(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    status = status.name,
    assignedTo = assignedTo,
    createdBy = createdBy,
    createdAt = createdAt,
    updatedAt = updatedAt,
    recurrence = recurrence.name,
    activeDays = activeDays.joinToString(","),
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName,
    parentChoreId = parentChoreId,
    dueDate = dueDate,
    proofFileId = proofFileId,
    proofs = encodeProofs(proofs)
)

fun ChoreEntity.toChore(): Chore = Chore(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    status = ChoreStatus.valueOf(status),
    assignedTo = assignedTo,
    createdBy = createdBy,
    createdAt = createdAt,
    updatedAt = updatedAt,
    recurrence = org.aals.family.chore.core.domain.model.Recurrence.valueOf(recurrence),
    activeDays = activeDays.split(",").filter { it.isNotEmpty() }.map { it.toInt() },
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName,
    parentChoreId = parentChoreId,
    dueDate = dueDate,
    proofFileId = proofFileId,
    proofs = decodeProofs(proofs).map { it.toDomain() }
)

fun Chore.toEntity(): ChoreEntity = ChoreEntity(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    status = status.name,
    assignedTo = assignedTo,
    createdBy = createdBy,
    createdAt = createdAt,
    updatedAt = updatedAt,
    recurrence = recurrence.name,
    activeDays = activeDays.joinToString(","),
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName,
    parentChoreId = parentChoreId,
    dueDate = dueDate,
    proofFileId = proofFileId,
    proofs = encodeProofs(proofs.map { it.toDto() })
)

private val OPEN_STATUSES = setOf(ChoreStatus.PENDING.name, ChoreStatus.IN_PROGRESS.name)
private val SUBMITTED_STATUSES = setOf(ChoreStatus.PENDING_APPROVAL.name, ChoreStatus.COMPLETED.name)

/**
 * True when the queued change is an unsent submission, or an approval that replaced one. Such an approval keeps
 * the submission's [ChoreEntity.pendingActionAt], so it differs from [ChoreEntity.updatedAt].
 */
private fun ChoreEntity.holdsSubmission(): Boolean = pendingActionAt != null &&
    (status in SUBMITTED_STATUSES || (status == ChoreStatus.APPROVED.name && pendingActionAt != updatedAt))

/** Single-device status change; keep the proof rules equal to the server's `SqlChoreRepository.updateChoreStatus`. */
private fun ChoreEntity.withLocalStatus(newStatus: ChoreStatus, now: Long): ChoreEntity {
    val sentBack = status in SUBMITTED_STATUSES && newStatus.name in OPEN_STATUSES
    val outcome = when {
        status == newStatus.name -> null
        sentBack -> ProofOutcome.DECLINED
        newStatus == ChoreStatus.APPROVED -> ProofOutcome.APPROVED
        newStatus == ChoreStatus.REJECTED -> ProofOutcome.REJECTED
        else -> null
    }
    val history = decodeProofs(proofs)
    return copy(
        status = newStatus.name,
        updatedAt = now,
        proofFileId = proofFileId.takeUnless { sentBack },
        proofs = if (outcome == null || proofFileId == null) proofs else encodeProofs(
            history.map {
                val underReview = it.fileId == proofFileId && it.outcome == ProofOutcome.SUBMITTED
                if (underReview) it.copy(outcome = outcome, decidedAt = now) else it
            }
        )
    )
}

/** This row with [newStatus] queued; a create still queued stays one. */
private fun ChoreEntity.withQueuedStatus(newStatus: ChoreStatus, adminId: String?, now: Long): ChoreEntity = copy(
    status = newStatus.name,
    updatedAt = now,
    syncState = if (syncState == SyncState.PENDING_CREATE.name) syncState else SyncState.PENDING_UPDATE.name,
    pendingAdminId = adminId,
    pendingActionAt = if (newStatus == ChoreStatus.APPROVED && holdsSubmission()) pendingActionAt else now,
    confirmedStatus = if (syncState == SyncState.SYNCED.name) status else confirmedStatus
)

private fun ChoreEntity.synced(): ChoreEntity =
    copy(syncState = SyncState.SYNCED.name, pendingAdminId = null, pendingActionAt = null, confirmedStatus = null)

/** A device picture path (not a preset or server file name); uploaded, never sent as `iconName`. */
internal fun isLocalPicturePath(iconName: String): Boolean =
    !iconName.startsWith(BUNDLED_PREFIX) && iconName.any { it == '/' || it == '\\' } // backslash: Windows desktop

/** A stored file name on the server, not a preset or a path. */
internal fun isServerPictureName(iconName: String): Boolean =
    iconName.isNotBlank() && !iconName.startsWith(BUNDLED_PREFIX) && iconName.none { it == '/' || it == '\\' } && iconName != ".."

/** Downloads keep the server's name; the server stores an upload as `<uuid>_<file name>`. */
internal fun isCopyOf(localPath: String, serverName: String): Boolean {
    val fileName = localPath.toPath().name
    return serverName == fileName || serverName.endsWith("_$fileName")
}

private data class MissingPicture(val familyId: String, val choreId: String, val serverName: String)

private fun ChoreEntity.toCreateRequest() = CreateChoreRequest(
    id = id,
    familyId = familyId,
    name = name,
    description = description,
    points = points,
    assignedTo = assignedTo,
    createdBy = createdBy,
    recurrence = org.aals.family.chore.core.domain.model.Recurrence.valueOf(recurrence),
    activeDays = activeDays.split(",").filter { it.isNotEmpty() }.map { it.toInt() },
    activeWindowStart = activeWindowStart,
    activeWindowEnd = activeWindowEnd,
    penalty = penalty,
    requiresPhotoProof = requiresPhotoProof,
    iconName = iconName?.takeUnless(::isLocalPicturePath),
    parentChoreId = parentChoreId,
    dueDate = dueDate
)
