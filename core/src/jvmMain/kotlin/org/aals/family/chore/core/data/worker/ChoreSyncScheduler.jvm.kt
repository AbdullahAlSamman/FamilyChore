package org.aals.family.chore.core.data.worker

import co.touchlab.kermit.Logger

actual object ChoreSyncScheduler {
    actual fun schedule(familyId: String) {
        // Desktop background sync requires custom scheduling, not currently implemented
        Logger.d { "ChoreSyncScheduler.schedule: Background sync not yet supported on Desktop" }
    }

    actual fun cancel() {
        Logger.d { "ChoreSyncScheduler.cancel: Background sync not yet supported on Desktop" }
    }
}
