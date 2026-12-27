package org.aals.family.chore.core.data.repository

import org.aals.family.chore.core.data.local.PinAttemptStore
import org.aals.family.chore.core.data.local.PinAttempts

class FakePinAttemptStore : PinAttemptStore {
    val attempts = mutableMapOf<String, PinAttempts>()
    override suspend fun get(userId: String): PinAttempts = attempts[userId] ?: PinAttempts()
    override suspend fun save(userId: String, attempts: PinAttempts) { this.attempts[userId] = attempts }
    override suspend fun clear(userId: String) { attempts.remove(userId) }
}
