package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.remote.ChoreDataSource
import org.aals.family.chore.core.data.mapper.decodeProofs
import org.aals.family.chore.core.data.mapper.encodeProofs
import org.aals.family.chore.core.data.mapper.toDomain
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.CreateChoreRequest
import org.aals.family.chore.core.data.remote.dto.UpdateChoreStatusRequest
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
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
import org.aals.family.chore.core.domain.util.onFailure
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
import kotlinx.coroutines.flow.map as flowMap

class ChoreRepositoryImpl(
    private val choreDao: ChoreDao,
    private val choreDataSource: ChoreDataSource,
    private val choreImageRepository: ChoreImageRepository,
    private val tokenStorage: TokenStorage,
    private val connectivityRepository: ConnectivityRepository,
    private val timeProvider: TimeProvider,
    private val logger: Logger
) : ChoreRepository {
    override fun getChoresForFamily(familyId: String): Flow<List<Chore>> {
        return choreDao.getChores(familyId).flowMap { entities ->
            entities.map { it.toChore() }
        }
    }

    override fun getChoresForUser(userId: String): Flow<List<Chore>> {
        return choreDao.getChoresForUser(userId).flowMap { entities ->
            entities.map { it.toChore() }
        }
    }

    private val syncMutex = Mutex()
    // A channel, not a SharedFlow: a refusal found by a background sync waits for the next dashboard.
    private val _refusedChanges = Channel<RefusedChange>(REFUSED_BUFFER, BufferOverflow.DROP_OLDEST)
    override val refusedChanges: Flow<RefusedChange> = _refusedChanges.receiveAsFlow()

    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        logger.d { "Creating chore: ${chore.name}" }
        if (tokenStorage.getOfflineMode() == true) {
            choreDao.upsertChore(chore.toEntity())
            return Result.Success(Unit)
        }
        return syncMutex.withLock {
            // Queued first, so a crash or lost response leaves it for the next sync to send.
            val queued = chore.toEntity().copy(syncState = SyncState.PENDING_CREATE.name)
            choreDao.upsertChore(queued)
            when (val outcome = pushCreate(queued)) {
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
            choreDao.getChoreById(choreId, familyId)?.let {
                choreDao.upsertChore(it.copy(status = newStatus.name, updatedAt = now))
            }
            return Result.Success(Unit)
        }

        return syncMutex.withLock {
            var currentChore = choreDao.getChoreById(choreId, familyId)
                ?: return@withLock sendStatus(familyId, choreId, newStatus, adminId, now).map { Unit }

            // Send what is still queued for this chore first, so the server gets the changes in order.
            if (currentChore.syncState != SyncState.SYNCED.name) {
                // A refused create is reported here only for the system; a user gets the NOT_FOUND message instead.
                val outcome = pushPendingChore(currentChore, reportRefusedCreate = adminId == SYSTEM_ACTOR_ID)
                if (outcome is PushOutcome.Queued) {
                    // Still unreachable: replace the queued status with this one; the next sync sends it.
                    choreDao.upsertChore(
                        currentChore.copy(
                            status = newStatus.name,
                            updatedAt = now,
                            pendingAdminId = adminId,
                            pendingActionAt = now
                        )
                    )
                    return@withLock Result.Success(Unit)
                }
                // Gone if the create was refused; after a refused status it holds the server's status again.
                currentChore = choreDao.getChoreById(choreId, familyId)
                    ?: return@withLock Result.Error(DataError.Network.NOT_FOUND)
            }

            // Optimistic update, queued until the server confirms it.
            val queued = currentChore.copy(
                status = newStatus.name,
                updatedAt = now,
                syncState = SyncState.PENDING_UPDATE.name,
                pendingAdminId = adminId,
                pendingActionAt = now,
                confirmedStatus = currentChore.status
            )
            choreDao.upsertChore(queued)

            val result = sendStatus(familyId, choreId, newStatus, adminId, now)
            when {
                result is Result.Success -> {
                    choreDao.upsertChore(queued.synced())
                    Result.Success(Unit)
                }
                result is Result.Error && result.error.isServerRejection() -> {
                    // Refused: restore, except a system change to a chore the server never had (404), else the auto-reject resends it daily.
                    val keepSystemChangeToLocalOnlyChore =
                        adminId == SYSTEM_ACTOR_ID && result.error == DataError.Network.NOT_FOUND
                    if (keepSystemChangeToLocalOnlyChore) {
                        choreDao.upsertChore(queued.synced())
                    } else {
                        logger.w { "Server refused status $newStatus for chore $choreId (${result.error}); restoring local status" }
                        choreDao.upsertChore(currentChore)
                    }
                    result
                }
                else -> {
                    // No connection or 5xx: keep it queued; the next sync sends it again (the server accepts a repeated status).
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
        return syncMutex.withLock {
            pushPendingChores(familyId)
            choreDataSource.getChores(familyId)
                .onSuccess { dtos ->
                    dtos.forEach { upsertRemote(familyId, it) }
                    tokenStorage.saveLastSyncedAt(timeProvider.now())
                }
                .map { Unit }
        }
    }

    /** Sends every queued create, then every queued status change, oldest first. Caller holds [syncMutex]. */
    private suspend fun pushPendingChores(familyId: String) {
        val pending = choreDao.getPendingChores(familyId)
        if (pending.isEmpty()) return
        logger.i { "Sending ${pending.size} queued chore change(s) for family $familyId" }
        // Stop at the first change that is not sent: the rest would wait for the same timeout, and order is kept.
        for (entity in pending.filter { it.syncState == SyncState.PENDING_CREATE.name }) {
            if (pushCreate(entity) == PushOutcome.Queued) return
        }
        val updates = choreDao.getPendingChores(familyId)
            .filter { it.syncState == SyncState.PENDING_UPDATE.name }
            .sortedBy { it.pendingActionAt ?: it.updatedAt }
        for (entity in updates) {
            if (pushStatus(entity) == PushOutcome.Queued) return
        }
    }

    /** Sends whatever is queued for one chore: its create, then its status change. Caller holds [syncMutex]. */
    private suspend fun pushPendingChore(entity: ChoreEntity, reportRefusedCreate: Boolean): PushOutcome {
        if (entity.syncState == SyncState.PENDING_CREATE.name) {
            val created = pushCreate(entity, reportRefusedCreate)
            if (created != PushOutcome.Pushed) return created
        }
        val afterCreate = choreDao.getChoreById(entity.id, entity.familyId) ?: return PushOutcome.Pushed
        return if (afterCreate.syncState == SyncState.PENDING_UPDATE.name) pushStatus(afterCreate) else PushOutcome.Pushed
    }

    /** Sends a queued create and its picture; a refused create is deleted and reported. Caller holds [syncMutex]. */
    private suspend fun pushCreate(entity: ChoreEntity, reportRefused: Boolean = true): PushOutcome {
        return when (val result = choreDataSource.createChore(entity.toCreateRequest())) {
            is Result.Success -> {
                // Re-read: the picture may have been saved after this row was loaded.
                val local = choreDao.getChoreById(entity.id, entity.familyId) ?: entity
                if (pushPicture(local) == PushOutcome.Queued) return PushOutcome.Queued
                val dto = result.data
                if (local.pendingActionAt != null && dto.status.name != local.status) {
                    // A status change made before the create still has to be sent.
                    choreDao.upsertChore(
                        local.copy(syncState = SyncState.PENDING_UPDATE.name, confirmedStatus = dto.status.name)
                    )
                } else {
                    writeRemote(entity.familyId, dto, local)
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

    /** Uploads the device picture of a chore the server just created; only a temporary failure keeps it queued. */
    private suspend fun pushPicture(entity: ChoreEntity): PushOutcome {
        val path = entity.iconName?.takeIf(::isLocalPicturePath) ?: return PushOutcome.Pushed
        val result = choreImageRepository.uploadSavedPicture(entity.familyId, entity.id, path)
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

    /** Sends a queued status change with the time it was made; a refused one is reported and undone. Caller holds [syncMutex]. */
    private suspend fun pushStatus(entity: ChoreEntity): PushOutcome {
        val status = ChoreStatus.valueOf(entity.status)
        val result = sendStatus(entity.familyId, entity.id, status, entity.pendingAdminId, entity.pendingActionAt ?: entity.updatedAt)
        return when {
            result is Result.Success -> {
                choreDao.upsertChore(entity.synced())
                PushOutcome.Pushed
            }
            result is Result.Error && result.error.isServerRejection() -> {
                // Back to the server's status, so a held bonus or penalty is cancelled even if the pull fails.
                val restored = entity.confirmedStatus ?: entity.status
                logger.w { "Server refused queued status $status for chore ${entity.id} (${result.error}); back to $restored" }
                choreDao.upsertChore(entity.copy(status = restored).synced())
                _refusedChanges.trySend(RefusedChange.ChoreStatusChange(entity.familyId, entity.name))
                PushOutcome.Refused(result.error)
            }
            else -> {
                logger.w { "Queued status $status for chore ${entity.id} not sent yet: ${(result as Result.Error).error}" }
                PushOutcome.Queued
            }
        }
    }

    private suspend fun sendStatus(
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
        )
    )

    /**
     * Keeps the chore WebSocket open for as long as it is collected. Never throws: a failed or closed
     * socket is logged, the server health is re-checked (so the UI learns about the outage at once),
     * and the socket is reopened after an exponential backoff ([RECONNECT_INITIAL_DELAY] doubling up to
     * [RECONNECT_MAX_DELAY]). The wait ends early when the server becomes reachable again. Each reconnect
     * first re-syncs chores so changes made during the outage reach Room. Does nothing in offline mode.
     *
     * A socket whose server vanished without closing TCP (sleep, power loss, Wi-Fi switch) can wait
     * forever without an error, so the session is also closed when the health poll sees the server
     * go from reachable to unreachable. The engine heartbeat ([org.aals.family.chore.core.data.remote.HttpClientFactory.WEBSOCKET_PING_INTERVAL])
     * is a second guard on engines that support it.
     */
    override fun observeRemoteChanges(familyId: String): Flow<Unit> = flow {
        if (tokenStorage.getOfflineMode() == true) return@flow
        var failures = 0
        while (true) {
            if (failures > 0) {
                syncChores(familyId).onFailure { error ->
                    logger.w { "Catch-up chore sync before reconnecting failed: $error" }
                }
            }
            var failure: Throwable? = null
            var serverLost = false
            emitAll(
                choreDataSource.observeChoreSync(familyId)
                    .flowMap { choreDto ->
                        syncMutex.withLock { upsertRemote(choreDto.familyId, choreDto) }
                        tokenStorage.saveLastSyncedAt(timeProvider.now())
                        failures = 0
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

    /** Upserts a server DTO unless a newer change for the chore is still queued here (T51). Caller holds [syncMutex]. */
    private suspend fun upsertRemote(familyId: String, dto: ChoreDto) {
        val local = choreDao.getChoreById(dto.id, familyId)
        if (local != null && local.syncState != SyncState.SYNCED.name) {
            logger.d { "Skipping server copy of chore ${dto.id}: local change still queued (${local.syncState})" }
            return
        }
        writeRemote(familyId, dto, local)
    }

    /** Writes a server DTO as [SyncState.SYNCED] but keeps this device's picture path over the server's file name. */
    private suspend fun writeRemote(familyId: String, dto: ChoreDto, local: ChoreEntity?) {
        val localIcon = local?.iconName
        val remote = dto.iconName
        val keepLocal = localIcon != null && isLocalPicturePath(localIcon) &&
            (remote == null || (!remote.startsWith(BUNDLED_PREFIX) && !remote.contains("/")))
        val entity = dto.toEntity()
        choreDao.upsertChore(if (keepLocal) entity.copy(iconName = localIcon) else entity)
    }

    override suspend fun uploadPhotoProof(
        familyId: String,
        choreId: String,
        fileName: String,
        photoBytes: ByteArray
    ): Result<String, DataError> {
        return choreDataSource.uploadPhotoProof(
            familyId, choreId, fileName, photoBytes,
            clientMinutesOfDay = localMinutesOfDay(timeProvider.now()),
            clientIsoDayOfWeek = localIsoDayOfWeek(timeProvider.now())
        )
    }

    override suspend fun downloadPhotoProof(
        familyId: String,
        choreId: String,
        proofFileId: String
    ): Result<ByteArray, DataError> {
        return choreDataSource.downloadPhotoProof(familyId, choreId, proofFileId)
    }

    override suspend fun saveChoreImage(familyId: String, choreId: String, imageBytes: ByteArray): EmptyResult<DataError> =
        choreImageRepository.saveCustomPicture(familyId, choreId, imageBytes)

    override suspend fun saveChoreImagePreset(familyId: String, choreId: String, presetKey: String): EmptyResult<DataError> =
        choreImageRepository.savePreset(familyId, choreId, presetKey)

    override suspend fun downloadChoreImage(familyId: String, choreId: String): EmptyResult<DataError> =
        choreImageRepository.downloadImage(familyId, choreId)

    override suspend fun saveTempChoreImage(imageBytes: ByteArray): Result<String, DataError> =
        choreImageRepository.saveTempImage(imageBytes)

    override suspend fun clearTempChoreImage(filePath: String) =
        choreImageRepository.clearTempImage(filePath)

    override suspend fun saveChoreImageFromPath(familyId: String, choreId: String, filePath: String): EmptyResult<DataError> =
        choreImageRepository.saveCustomPictureFromPath(familyId, choreId, filePath)

    companion object {
        /** Refused changes kept until a dashboard collects them; the oldest is dropped beyond this (each is logged). */
        private const val REFUSED_BUFFER = 16

        /** Upload errors worth another try; anything else drops the picture so the queue is never blocked. */
        private val PICTURE_RETRY_ERRORS = setOf(
            DataError.Network.NO_INTERNET,
            DataError.Network.REQUEST_TIMEOUT,
            DataError.Network.TOO_MANY_REQUESTS,
            DataError.Network.SERVER_ERROR,
            DataError.Network.SERVICE_UNAVAILABLE,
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

private fun ChoreEntity.synced(): ChoreEntity =
    copy(syncState = SyncState.SYNCED.name, pendingAdminId = null, pendingActionAt = null, confirmedStatus = null)

/** A picture file on this device (not a preset or a server file name); it is uploaded, never sent as `iconName`. */
internal fun isLocalPicturePath(iconName: String): Boolean = !iconName.startsWith(BUNDLED_PREFIX) && iconName.contains("/")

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
