package org.aals.family.chore.core.data.worker

expect object ChoreSyncScheduler {
    fun schedule(familyId: String)
    fun cancel()
}
