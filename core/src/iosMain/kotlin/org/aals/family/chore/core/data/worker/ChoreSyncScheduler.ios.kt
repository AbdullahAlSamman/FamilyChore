package org.aals.family.chore.core.data.worker

import co.touchlab.kermit.Logger

actual object ChoreSyncScheduler {
    actual fun schedule(familyId: String) {
        // iOS background sync requires BackgroundTasks framework, not currently implemented
        Logger.d { "ChoreSyncScheduler.schedule: Background sync not yet supported on iOS" }
    }

    actual fun cancel() {
        Logger.d { "ChoreSyncScheduler.cancel: Background sync not yet supported on iOS" }
    }
}
