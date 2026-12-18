package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.data.local.dao.ChoreDao
import org.aals.family.chore.core.data.local.entity.ChoreEntity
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

    override suspend fun createChore(chore: Chore): Result<Unit, DataError> {
        logger.d { "Creating chore: ${chore.name}" }
        // Optimistic update
        choreDao.upsertChore(chore.toEntity())
        
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }

        val request = CreateChoreRequest(
            id = chore.id,
            familyId = chore.familyId,
            name = chore.name,
            description = chore.description,
            points = chore.points,
            assignedTo = chore.assignedTo,
            createdBy = chore.createdBy,
            recurrence = chore.recurrence,
            activeDays = chore.activeDays,
            activeWindowStart = chore.activeWindowStart,
            activeWindowEnd = chore.activeWindowEnd,
            penalty = chore.penalty,
            requiresPhotoProof = chore.requiresPhotoProof,
            iconName = chore.iconName,
            parentChoreId = chore.parentChoreId,
            dueDate = chore.dueDate
        )
        
        return choreDataSource.createChore(request).map { Unit }
    }

    override suspend fun updateChoreStatus(
        familyId: String,
        choreId: String,
        newStatus: ChoreStatus,
        adminId: String?
    ): Result<Unit, DataError> {
        logger.d { "Updating chore status: $choreId to $newStatus" }

        // Optimistic update
        val currentChore = choreDao.getChoreById(choreId, familyId)
        if (currentChore != null) {
            choreDao.upsertChore(
                currentChore.copy(
                    status = newStatus.name,
                    updatedAt = timeProvider.now()
                )
            )
        }

        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }

        val request = UpdateChoreStatusRequest(
            choreId = choreId,
            familyId = familyId,
            newStatus = newStatus,
            adminId = adminId,
            clientMinutesOfDay = localMinutesOfDay(timeProvider.now()),
            clientIsoDayOfWeek = localIsoDayOfWeek(timeProvider.now())
        )

        val result = choreDataSource.updateChoreStatus(request).map { Unit }
        // Server rejected the change (rule violation / not found): restore the previous local state.
        // Exception: the system's own change to a chore the server never had (404). The chore exists only
        // on this device, so its local status is the only record; undoing it would make the daily
        // auto-reject send the same request again on every dashboard load.
        val keepSystemChangeToLocalOnlyChore =
            adminId == SYSTEM_ACTOR_ID && result is Result.Error && result.error == DataError.Network.NOT_FOUND
        if (result is Result.Error && currentChore != null && result.error.isServerRejection() &&
            !keepSystemChangeToLocalOnlyChore
        ) {
            logger.w { "Server refused status $newStatus for chore $choreId (${result.error}); restoring local status" }
            choreDao.upsertChore(currentChore)
        }
        return result
    }

    override suspend fun syncChores(familyId: String): Result<Unit, DataError> {
        logger.d { "Syncing chores for family: $familyId" }
        if (tokenStorage.getOfflineMode() == true) {
            return Result.Success(Unit)
        }
        return choreDataSource.getChores(familyId)
            .onSuccess { dtos ->
                dtos.forEach { upsertRemote(familyId, it) }
                tokenStorage.saveLastSyncedAt(timeProvider.now())
            }
            .map { Unit }
    }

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
                        upsertRemote(choreDto.familyId, choreDto)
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

    /**
     * Upserts a server DTO but keeps a locally saved custom picture path: the server only
     * knows the uploaded file name, which must not overwrite the device-local file path.
     */
    private suspend fun upsertRemote(familyId: String, dto: ChoreDto) {
        val local = choreDao.getChoreById(dto.id, familyId)?.iconName
        val remote = dto.iconName
        val keepLocal = local != null && !local.startsWith("bundled:") && local.contains("/") &&
            (remote == null || (!remote.startsWith("bundled:") && !remote.contains("/")))
        val entity = dto.toEntity()
        choreDao.upsertChore(if (keepLocal) entity.copy(iconName = local) else entity)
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

private fun DataError.isServerRejection(): Boolean = this in setOf(
    DataError.Network.BAD_REQUEST,
    DataError.Network.CONFLICT,
    DataError.Network.NOT_FOUND,
    DataError.Network.FORBIDDEN,
    DataError.Network.VALIDATION_ERROR
)
