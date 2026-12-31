package org.aals.family.chore.auth

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import org.aals.family.chore.core.domain.model.InviteStatus

class PairingManager(
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val tokens = ConcurrentHashMap<String, PairingSession>()

    data class PairingSession(
        val familyId: String,
        val createdAt: Long,
        val isUsed: Boolean = false
    )

    fun generateToken(familyId: String): String {
        // QR-only, so length costs nothing; 256 bits makes guessing a live code infeasible.
        val token = random.nextUrlToken()
        tokens.values.removeIf { clock() - it.createdAt > REMEMBERED.inWholeMilliseconds }
        tokens[token] = PairingSession(familyId, createdAt = clock())
        return token
    }

    fun validateToken(token: String): String? {
        val session = tokens[token] ?: return null
        return session.familyId.takeIf { !session.isUsed && !session.isExpired() }
    }

    /** Atomically consumes the token; returns true only for the single caller that used it. */
    fun consumeToken(token: String): Boolean {
        val session = tokens[token]?.takeIf { !it.isUsed } ?: return false
        return tokens.replace(token, session, session.copy(isUsed = true))
    }

    /** For the parent who shows the code. A code of another family reads like an unknown one. */
    fun statusOf(token: String, familyId: String): InviteStatus {
        val session = tokens[token]?.takeIf { it.familyId == familyId }
        return when {
            session == null -> InviteStatus.EXPIRED
            session.isUsed -> InviteStatus.USED
            session.isExpired() -> InviteStatus.EXPIRED
            else -> InviteStatus.ACTIVE
        }
    }

    private fun PairingSession.isExpired() = clock() - createdAt > VALID.inWholeMilliseconds

    private companion object {
        /** Short, as anyone who sees the QR can join; the open dialog shows the next code. */
        val VALID = 2.minutes

        /** A parent's phone that slept meanwhile still learns that its code was used. */
        val REMEMBERED = 24.hours
    }
}
