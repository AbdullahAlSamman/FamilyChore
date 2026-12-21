package org.aals.family.chore.auth

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

class PairingManager(
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val tokens = ConcurrentHashMap<String, PairingSession>()

    data class PairingSession(
        val familyId: String,
        val createdAt: Long
    )

    fun generateToken(familyId: String): String {
        // QR-only, so length costs nothing; 256 bits makes guessing a live code infeasible.
        val token = random.nextUrlToken()
        tokens[token] = PairingSession(familyId, createdAt = clock())
        return token
    }

    fun validateToken(token: String): String? {
        val session = tokens[token] ?: return null
        // Expire after 10 minutes
        if (clock() - session.createdAt > 10.minutes.inWholeMilliseconds) {
            tokens.remove(token)
            return null
        }
        return session.familyId
    }

    /** Atomically consumes the token; returns true only for the single caller that removed it. */
    fun consumeToken(token: String): Boolean = tokens.remove(token) != null
}
