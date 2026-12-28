package org.aals.family.chore.core.data.repository

import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.aals.family.chore.core.data.local.PinAttemptStore
import org.aals.family.chore.core.data.local.PinAttempts
import org.aals.family.chore.core.data.local.dao.UserDao
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.SlowPinHash
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.time.Duration.Companion.minutes

/**
 * Who signed in on this device with the server, to let them in while it is down (multi-device mode).
 * The `pin` column holds a [SlowPinHash] or [NO_PIN]; null means the member never signed in here.
 */
class SavedSignIns(
    private val userDao: UserDao,
    private val attemptStore: PinAttemptStore,
    private val tokenStorage: TokenStorage,
    private val timeProvider: TimeProvider,
    private val logger: Logger,
) {
    /** One check at a time, or parallel guesses would all pass the limit. */
    private val checkMutex = Mutex()

    /** After a sign-in with the server; [pinHash] null: without a PIN. */
    suspend fun remember(user: User, pinHash: String?) {
        // Right after joining a family the member may not be saved yet.
        userDao.saveServerUser(user.toEntity())
        save(user.id, user.familyId, pinHash)
    }

    /** This device set a new PIN; does nothing for a member who never signed in here. */
    suspend fun changePin(userId: String, pinHash: String) {
        val saved = userDao.getUserById(userId)?.takeIf { it.pin != null } ?: return
        save(userId, saved.familyId, pinHash)
    }

    suspend fun forget(userId: String) {
        val familyId = userDao.getUserById(userId)?.familyId ?: return
        userDao.updatePin(userId, familyId, null)
    }

    suspend fun forgetFamily(familyId: String) = userDao.clearPins(familyId)

    /** The errors match the server's: UNAUTHORIZED wrong PIN, FORBIDDEN has a PIN, TOO_MANY_REQUESTS locked. */
    suspend fun check(userId: String, pinHash: String?): EmptyResult<DataError.Network> = checkMutex.withLock {
        val familyId = tokenStorage.getFamilyId()
        val user = userDao.getUserById(userId)?.takeIf { it.familyId == familyId }
        val saved = user?.pin
        when {
            saved == NO_PIN && pinHash == null && !user.requiresPin -> Result.Success(Unit)
            saved == null || !SlowPinHash.isSlowHash(saved) -> Result.Error(DataError.Network.SIGN_IN_NEEDS_SERVER)
            pinHash == null -> Result.Error(DataError.Network.FORBIDDEN)
            else -> checkPin(userId, saved, pinHash)
        }
    }

    private suspend fun checkPin(userId: String, saved: String, pinHash: String): EmptyResult<DataError.Network> {
        val now = timeProvider.now()
        val before = attemptStore.get(userId)
        if (before.lockedUntil != null && before.lockedUntil > now) {
            val latestEnd = now + LOCKOUT.inWholeMilliseconds
            // Only a clock that was set back gives a longer lock.
            if (before.lockedUntil > latestEnd) attemptStore.save(userId, before.copy(lockedUntil = latestEnd))
            return Result.Error(DataError.Network.TOO_MANY_REQUESTS)
        }
        // An expired lock starts a fresh count.
        val failures = (if (before.lockedUntil == null) before.failures else 0) + 1
        // Counted first, so closing the app during the check gives no free guess.
        attemptStore.save(userId, PinAttempts(failures, if (failures >= MAX_FAILURES) now + LOCKOUT.inWholeMilliseconds else null))
        if (!withContext(Dispatchers.Default) { SlowPinHash.matches(saved, pinHash) }) {
            if (failures >= MAX_FAILURES) logger.w { "Sign-in from saved data locked for user $userId after repeated wrong PINs" }
            return Result.Error(DataError.Network.UNAUTHORIZED)
        }
        attemptStore.clear(userId)
        return Result.Success(Unit)
    }

    private suspend fun save(userId: String, familyId: String, pinHash: String?) {
        val value = if (pinHash == null) NO_PIN else withContext(Dispatchers.Default) { SlowPinHash.create(pinHash) }
        userDao.updatePin(userId, familyId, value)
        attemptStore.clear(userId)
    }

    companion object {
        /** The member signed in here without a PIN. */
        const val NO_PIN = "none"
        const val MAX_FAILURES = 5
        val LOCKOUT = 5.minutes
    }
}
