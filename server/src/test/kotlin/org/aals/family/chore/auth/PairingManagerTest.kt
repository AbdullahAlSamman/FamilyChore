package org.aals.family.chore.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import org.aals.family.chore.core.domain.model.InviteStatus

class PairingManagerTest {

    private var now = 1_000L
    private val manager = PairingManager(clock = { now })

    @Test
    fun `pairing codes are 32 random url-safe bytes and never repeat`() {
        val codes = List(20) { manager.generateToken("f1") }

        assertEquals(codes.size, codes.toSet().size)
        assertTrue(codes.all { it.length == 43 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } })
    }

    @Test
    fun `code resolves to its family until it expires after 10 minutes`() {
        val code = manager.generateToken("f1")

        now += 10.minutes.inWholeMilliseconds
        assertEquals("f1", manager.validateToken(code))

        now += 1
        assertNull(manager.validateToken(code))
    }

    @Test
    fun `code is consumed once`() {
        val code = manager.generateToken("f1")

        assertTrue(manager.consumeToken(code))
        assertFalse(manager.consumeToken(code))
        assertNull(manager.validateToken(code))
    }

    @Test
    fun `unknown code is rejected`() {
        assertNull(manager.validateToken("ABC123"))
    }

    @Test
    fun `a parent learns whether the code still works, was used or expired`() {
        val shown = manager.generateToken("f1")
        val joined = manager.generateToken("f1")
        manager.consumeToken(joined)

        assertEquals(InviteStatus.ACTIVE, manager.statusOf(shown, "f1"))
        assertEquals(InviteStatus.USED, manager.statusOf(joined, "f1"))
        // Another family learns nothing, and neither does anyone about codes from before a restart.
        assertEquals(InviteStatus.EXPIRED, manager.statusOf(joined, "f2"))
        assertEquals(InviteStatus.EXPIRED, manager.statusOf("ABC123", "f1"))

        now += 10.minutes.inWholeMilliseconds + 1
        assertEquals(InviteStatus.EXPIRED, manager.statusOf(shown, "f1"))
        assertEquals(InviteStatus.USED, manager.statusOf(joined, "f1"))
        assertFalse(manager.consumeToken(joined))
    }

    @Test
    fun `codes are forgotten a day later`() {
        val joined = manager.generateToken("f1")
        manager.consumeToken(joined)

        now += 24.hours.inWholeMilliseconds + 1
        manager.generateToken("f1")

        assertEquals(InviteStatus.EXPIRED, manager.statusOf(joined, "f1"))
        assertFalse(manager.consumeToken(joined))
    }
}
