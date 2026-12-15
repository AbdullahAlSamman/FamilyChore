package org.aals.family.chore.core.domain.sync

/** Schedules periodic background chore sync. Platform behavior lives behind the data-layer implementation. */
interface BackgroundSyncScheduler {
    fun schedule(familyId: String)
    fun cancel()
}
