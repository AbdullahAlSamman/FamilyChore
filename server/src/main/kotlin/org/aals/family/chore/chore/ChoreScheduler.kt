package org.aals.family.chore.chore

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.usecase.planChoreGeneration
import org.aals.family.chore.domain.repository.ChoreRepository
import org.aals.family.chore.domain.repository.FamilyRepository
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Server-side daily chore upkeep for every family: auto-rejects missed recurring instances (actor `system`) and
 * creates today's and tomorrow's instances, then broadcasts each change. Runs on start, every [interval] (so a new
 * day is picked up within one interval), and for one family right after it gets a new recurring chore. Uses the server's [timeZone]; a per-family zone is deferred (#40).
 */
class ChoreScheduler(
    private val choreRepository: ChoreRepository,
    private val familyRepository: FamilyRepository,
    private val sessionManager: ChoreSessionManager,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    private val interval: Duration = 15.minutes,
) {
    // The timer and a chore create may run together; both would insert the same instance id.
    private val upkeepMutex = Mutex()

    fun start(scope: CoroutineScope): Job = scope.launch {
        while (isActive) {
            try {
                runOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.e(e) { "Chore upkeep run failed; retrying in $interval" }
            }
            delay(interval)
        }
    }

    suspend fun runOnce() {
        familyRepository.getAllFamilies().forEach { family -> runForFamily(family.id) }
    }

    /** Never throws except on cancellation: a failure must not stop other families or fail the chore create. */
    suspend fun runForFamily(familyId: String) {
        try {
            upkeepMutex.withLock { keepUp(familyId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(e) { "Chore upkeep for family $familyId failed; retrying in $interval" }
        }
    }

    private suspend fun keepUp(familyId: String) {
        val plan = planChoreGeneration(choreRepository.getChoresByFamily(familyId), clock(), timeZone)

        val rejected = plan.missed.count { missed ->
            // Expected status guards against a child submitting at the same moment.
            choreRepository.updateChoreStatus(
                choreId = missed.id,
                familyId = familyId,
                newStatus = ChoreStatus.REJECTED,
                actorId = SYSTEM_ACTOR_ID,
                expectedStatus = missed.status
            ).also { if (it) broadcast(familyId, missed.id) }
        }
        val created = plan.newInstances.count { instance ->
            if (choreRepository.getChoreById(instance.id) != null) return@count false
            choreRepository.createChore(instance, SYSTEM_ACTOR_ID)
            broadcast(familyId, instance.id)
            true
        }
        if (rejected > 0 || created > 0) {
            Logger.i { "Chore upkeep for family $familyId: $rejected missed instances rejected by $SYSTEM_ACTOR_ID, $created created" }
        }
    }

    private suspend fun broadcast(familyId: String, choreId: String) {
        choreRepository.getChoreById(choreId)?.let { sessionManager.broadcastChoreUpdate(familyId, it.toDto()) }
    }
}
