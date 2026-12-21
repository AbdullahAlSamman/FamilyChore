package org.aals.family.chore.auth

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/**
 * Locks PIN verification for a user after [maxFailures] wrong PINs in a row, for [lockout].
 * In memory: a server restart clears it, which an attacker on the LAN cannot trigger.
 * Check the lockout, verify and record inside one [attempt], or parallel guesses all pass the check.
 */
class PinAttemptLimiter(
    private val maxFailures: Int = 5,
    private val lockout: Duration = 5.minutes,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Attempts(val failures: Int, val lockedUntil: Long?)

    private val attempts = ConcurrentHashMap<String, Attempts>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Runs [block] with no other attempt for [userId] at the same time; other users are not held up. */
    suspend fun <T> attempt(userId: String, block: suspend () -> T): T =
        locks.computeIfAbsent(userId) { Mutex() }.withLock { block() }

    /** Time left on [userId]'s lockout, or null when a PIN may be checked. */
    fun remainingLockout(userId: String): Duration? {
        val until = attempts[userId]?.lockedUntil ?: return null
        val left = until - clock()
        return if (left > 0) left.milliseconds else null
    }

    /** Counts a wrong PIN; returns true when this failure starts a lockout. */
    fun recordFailure(userId: String): Boolean {
        val updated = attempts.compute(userId) { _, current ->
            // An expired lockout starts a fresh count.
            val previous = current?.takeIf { it.lockedUntil == null || it.lockedUntil > clock() }
            val failures = (previous?.failures ?: 0) + 1
            Attempts(failures, if (failures >= maxFailures) clock() + lockout.inWholeMilliseconds else null)
        }!!
        return updated.failures == maxFailures
    }

    /** A correct PIN clears the count. */
    fun reset(userId: String) {
        attempts.remove(userId)
    }
}
