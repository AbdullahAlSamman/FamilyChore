package org.aals.family.chore.core.domain.util

import okio.ByteString
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import kotlin.experimental.xor

/**
 * Salted, slow hash of a PIN hash, for a check on this device only: `pbkdf2$<iterations>$<salt>$<key>`.
 * The server does not accept it as a PIN, unlike the SHA-256 it is made from.
 */
object SlowPinHash {
    /** A whole check took 0.2 to 0.3 s on an emulator; not timed on a slow phone. */
    const val ITERATIONS = 50_000
    private const val PREFIX = "pbkdf2"

    fun create(pinHash: String, iterations: Int = ITERATIONS): String {
        val salt = randomUUID().encodeUtf8()
        return listOf(PREFIX, iterations, salt.hex(), pbkdf2Sha256(pinHash.encodeUtf8(), salt, iterations).hex()).joinToString("$")
    }

    fun isSlowHash(stored: String?): Boolean = stored?.startsWith("$PREFIX$") == true

    /** False also for a value that [create] did not make. */
    fun matches(stored: String, pinHash: String): Boolean {
        val parts = stored.split("$")
        val iterations = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
        if (parts.size != 4 || parts[0] != PREFIX || iterations == null) return false
        return try {
            pbkdf2Sha256(pinHash.encodeUtf8(), parts[2].decodeHex(), iterations) == parts[3].decodeHex()
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

/** PBKDF2-HMAC-SHA256 (RFC 8018), one 32-byte block. Android has its own only from API 26. */
internal fun pbkdf2Sha256(password: ByteString, salt: ByteString, iterations: Int): ByteString {
    var block = (salt.toByteArray() + byteArrayOf(0, 0, 0, 1)).toByteString().hmacSha256(password)
    val key = block.toByteArray()
    repeat(iterations - 1) {
        block = block.hmacSha256(password)
        for (i in key.indices) key[i] = key[i] xor block[i]
    }
    return key.toByteString()
}
