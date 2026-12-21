package org.aals.family.chore.auth

import java.security.SecureRandom
import java.util.Base64

private const val TOKEN_BYTES = 32

/** 32 random bytes as unpadded Base64url (43 characters); used for bearer tokens and pairing codes. */
internal fun SecureRandom.nextUrlToken(): String {
    val bytes = ByteArray(TOKEN_BYTES).also(::nextBytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
