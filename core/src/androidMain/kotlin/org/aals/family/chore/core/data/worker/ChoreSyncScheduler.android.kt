package org.aals.family.chore.core.data.worker

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import co.touchlab.kermit.Logger
import java.util.concurrent.TimeUnit
import org.koin.java.KoinJavaComponent.getKoin

actual object ChoreSyncScheduler {

    actual fun schedule(familyId: String) {
        Logger.d { "Scheduling periodic ChoreSyncWorker for family: $familyId" }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val workRequest = PeriodicWorkRequestBuilder<ChoreSyncWorker>(15L, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setInputData(workDataOf(ChoreSyncWorker.KEY_FAMILY_ID to familyId))
            .build()

        val context = getKoin().get<android.content.Context>()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            ChoreSyncWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE, // Update existing to keep constraints fresh
            workRequest
        )
    }

    actual fun cancel() {
        Logger.d { "Cancelling ChoreSyncWorker" }
        val context = getKoin().get<android.content.Context>()
        WorkManager.getInstance(context).cancelUniqueWork(ChoreSyncWorker.WORK_NAME)
    }
}
