package org.aals.family.chore.core.domain.util

import okio.ByteString.Companion.toByteString

/**
 * Extension to hash a string using SHA-256 for secure local storage.
 */
fun String.toSha256(): String {
    return this.encodeToByteArray().toByteString().sha256().hex()
}

/** Hash of a PIN. The same digits typed in another script (`١٢٣٤`) are the same PIN. */
fun String.toPinHash(): String = toAsciiDigits().toSha256()

/** Every decimal digit of any script as `0`-`9`; other characters stay. */
fun String.toAsciiDigits(): String =
    map { if (it.isDigit()) '0' + it.digitToInt() else it }.joinToString("")
