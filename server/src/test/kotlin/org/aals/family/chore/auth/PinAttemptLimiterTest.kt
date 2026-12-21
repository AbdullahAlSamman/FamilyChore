package org.aals.family.chore.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class PinAttemptLimiterTest {

    private var now = 0L
    private val limiter = PinAttemptLimiter(maxFailures = 3, lockout = 5.minutes, clock = { now })

    @Test
    fun `locks after the configured failures in a row`() {
        assertFalse(limiter.recordFailure("u1"))
        assertFalse(limiter.recordFailure("u1"))
        assertNull(limiter.remainingLockout("u1"))

        assertTrue(limiter.recordFailure("u1"))

        assertEquals(5.minutes, limiter.remainingLockout("u1"))
    }

    @Test
    fun `lockout ends after its duration and the count starts again`() {
        repeat(3) { limiter.recordFailure("u1") }

        now += 5.minutes.inWholeMilliseconds
        assertNull(limiter.remainingLockout("u1"))

        assertFalse(limiter.recordFailure("u1"))
        assertNull(limiter.remainingLockout("u1"))
    }

    @Test
    fun `reset clears the count`() {
        repeat(2) { limiter.recordFailure("u1") }

        limiter.reset("u1")

        assertFalse(limiter.recordFailure("u1"))
        assertFalse(limiter.recordFailure("u1"))
        assertNull(limiter.remainingLockout("u1"))
    }

    @Test
    fun `users are counted separately`() {
        repeat(3) { limiter.recordFailure("u1") }

        assertNull(limiter.remainingLockout("u2"))
        assertFalse(limiter.recordFailure("u2"))
    }
}
