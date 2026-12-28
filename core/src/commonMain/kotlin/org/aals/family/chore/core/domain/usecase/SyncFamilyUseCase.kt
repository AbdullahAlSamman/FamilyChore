package org.aals.family.chore.core.domain.usecase

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.TokenStorage
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.EmptyResult
import org.aals.family.chore.core.domain.util.Result

/**
 * The one full sync: sends queued changes, then pulls everything the signed-in user may see.
 * Calls made while a sync runs share a single further run. Must be a singleton.
 */
class SyncFamilyUseCase(
    private val choreRepository: ChoreRepository,
    private val transactionRepository: TransactionRepository,
    private val behaviorRepository: BehaviorRepository,
    private val rewardRepository: RewardRepository,
    private val authRepository: AuthRepository,
    private val tokenStorage: TokenStorage,
    private val logger: Logger,
) {
    private data class FinishedRun(val number: Int, val familyId: String, val result: EmptyResult<DataError>)

    private val mutex = Mutex()
    private val startedRuns = MutableStateFlow(0)
    private var lastFinished: FinishedRun? = null

    /** Returns the first error; everything that could still be synced was. */
    suspend operator fun invoke(familyId: String): EmptyResult<DataError> {
        val startedBefore = startedRuns.value
        return mutex.withLock {
            // Only a run that started after this call has surely seen what it was called for.
            lastFinished?.takeIf { it.number > startedBefore && it.familyId == familyId }?.let { return@withLock it.result }
            startedRuns.update { it + 1 }
            val number = startedRuns.value
            sync(familyId).also { lastFinished = FinishedRun(number, familyId, it) }
        }
    }

    private suspend fun sync(familyId: String): EmptyResult<DataError> {
        if (tokenStorage.getOfflineMode() == true) return Result.Success(Unit)
        val userId = tokenStorage.getSession()?.userId
        if (userId == null) {
            logger.i { "No one signed in; family $familyId syncs after the next sign-in" }
            return Result.Success(Unit)
        }
        var isParent = false
        // Chores first: points of a decision wait for its chore status.
        val steps = listOf<Pair<String, suspend () -> Result<Unit, DataError>>>(
            "chores" to { choreRepository.syncChores(familyId) },
            "points" to { transactionRepository.syncTransactions(familyId) },
            "members" to {
                when (val members = authRepository.getFamilyMembers(familyId)) {
                    is Result.Error -> members
                    is Result.Success -> {
                        isParent = members.data.any { it.id == userId && it.role == UserRole.PARENT }
                        Result.Success(Unit)
                    }
                }
            },
            // The server gives the list to parents only.
            "behaviors" to { if (isParent) behaviorRepository.syncBehaviors(familyId) else Result.Success(Unit) },
            // After the points: an approved request never frees its points before they are taken.
            "rewards" to { rewardRepository.syncRewards(familyId) },
        )
        var firstError: Result.Error<DataError>? = null
        for ((name, step) in steps) {
            val error = (runStep(name, step) as? Result.Error)?.error ?: continue
            logger.w { "Sync of $name of family $familyId failed: $error" }
            firstError = firstError ?: Result.Error(error)
            // The rest would only wait for the same timeout.
            if (error in UNREACHABLE_ERRORS) break
        }
        return firstError ?: Result.Success(Unit)
    }

    private suspend fun runStep(name: String, step: suspend () -> Result<Unit, DataError>): Result<Unit, DataError> = try {
        step()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Returned, not thrown: a failed write must not end the caller's other work.
        logger.e(e) { "Sync of $name threw" }
        Result.Error(DataError.Local.UNKNOWN)
    }

    private companion object {
        val UNREACHABLE_ERRORS = setOf<DataError>(
            DataError.Network.NO_INTERNET,
            DataError.Network.REQUEST_TIMEOUT,
            DataError.Network.SERVICE_UNAVAILABLE,
        )
    }
}
