package org.aals.family.chore.core.data.worker

import org.aals.family.chore.core.domain.sync.BackgroundSyncScheduler

/** Delegates to the per-platform [ChoreSyncScheduler] (expect/actual). */
class ChoreBackgroundSyncScheduler : BackgroundSyncScheduler {
    override fun schedule(familyId: String) = ChoreSyncScheduler.schedule(familyId)
    override fun cancel() = ChoreSyncScheduler.cancel()
}
