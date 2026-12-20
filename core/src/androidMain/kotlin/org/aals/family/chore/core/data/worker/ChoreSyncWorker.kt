package org.aals.family.chore.core.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.usecase.ChoreGenerationUseCase
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import co.touchlab.kermit.Logger

class ChoreSyncWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams), KoinComponent {

    private val choreRepository: ChoreRepository by inject()
    private val transactionRepository: TransactionRepository by inject()
    private val choreGenerationUseCase: ChoreGenerationUseCase by inject()

    override suspend fun doWork(): Result {
        val familyId = inputData.getString(KEY_FAMILY_ID)

        if (familyId.isNullOrBlank()) {
            Logger.e { "ChoreSyncWorker failed: Missing familyId" }
            return Result.failure()
        }

        Logger.d { "ChoreSyncWorker running for family: $familyId" }
        
        // Generate instances before syncing
        choreGenerationUseCase(familyId)

        // Chores first: a held bonus or penalty is only sent once its chore status is confirmed (T51).
        val choreResult = choreRepository.syncChores(familyId)
        val result = if (choreResult is org.aals.family.chore.core.domain.util.Result.Error) {
            choreResult
        } else {
            transactionRepository.syncTransactions(familyId)
        }
        return when (result) {
            is org.aals.family.chore.core.domain.util.Result.Success -> {
                Logger.d { "ChoreSyncWorker succeeded" }
                Result.success()
            }
            is org.aals.family.chore.core.domain.util.Result.Error -> {
                if (result.error is DataError.Network) {
                    Logger.e { "ChoreSyncWorker network error, will retry" }
                    Result.retry()
                } else {
                    Logger.e { "ChoreSyncWorker failed: ${result.error}" }
                    Result.failure()
                }
            }
        }
    }

    companion object {
        const val KEY_FAMILY_ID = "KEY_FAMILY_ID"
        const val WORK_NAME = "ChoreSyncWork"
    }
}
