package org.aals.family.chore.auth

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
    fun `parallel guesses cannot get more checks than the limit`() = runBlocking {
        var checked = 0
        coroutineScope {
            repeat(20) {
                launch {
                    limiter.attempt("u1") {
                        if (limiter.remainingLockout("u1") == null) {
                            checked++
                            delay(1) // the database check lets the other guesses run
                            limiter.recordFailure("u1")
                        }
                    }
                }
            }
        }

        assertEquals(3, checked)
    }

    @Test
    fun `users are counted separately`() {
        repeat(3) { limiter.recordFailure("u1") }

        assertNull(limiter.remainingLockout("u2"))
        assertFalse(limiter.recordFailure("u2"))
    }
}
