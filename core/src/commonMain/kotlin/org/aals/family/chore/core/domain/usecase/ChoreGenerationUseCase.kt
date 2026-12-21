package org.aals.family.chore.core.domain.usecase

import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.repository.AppPreferencesRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.util.TimeProvider

/**
 * Applies [planChoreGeneration] to the local Room data. Single-device mode only: with a server, its chore job
 * does this, because a child session may not reject chores or create them in a parent's name.
 */
class ChoreGenerationUseCase(
    private val choreRepository: ChoreRepository,
    private val appPreferences: AppPreferencesRepository,
    private val timeProvider: TimeProvider
) {
    /** Does nothing with a server, whoever calls it. */
    suspend operator fun invoke(familyId: String) {
        if (appPreferences.getOfflineMode() != true) return
        val chores = choreRepository.getChoresForFamily(familyId).first()
        val plan = planChoreGeneration(chores, timeProvider.now(), TimeZone.currentSystemDefault())

        plan.missed.forEach { missedInstance ->
            choreRepository.updateChoreStatus(
                familyId = familyId,
                choreId = missedInstance.id,
                newStatus = ChoreStatus.REJECTED,
                adminId = SYSTEM_ACTOR_ID
            )
        }
        plan.newInstances.forEach { choreRepository.createChore(it) }
    }
}
