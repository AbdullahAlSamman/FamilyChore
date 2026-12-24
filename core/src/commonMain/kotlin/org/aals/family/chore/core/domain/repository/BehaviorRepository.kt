package org.aals.family.chore.core.domain.repository

import kotlinx.coroutines.flow.Flow
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.BehaviorListStatus
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result

/** The family's behavior list. Changes go to the server first and are never queued. */
interface BehaviorRepository {
    /** Behaviors that are not removed, oldest first. */
    fun getBehaviors(familyId: String): Flow<List<BehaviorItem>>

    /** Tells an empty list from one that was never pulled. */
    fun getListStatus(familyId: String): Flow<BehaviorListStatus>

    /** Replaces the saved list with the server's; does nothing in single-device mode. */
    suspend fun syncBehaviors(familyId: String): Result<Unit, DataError>

    /** Safe to repeat with the same id after a lost response. */
    suspend fun addBehavior(item: BehaviorItem): Result<Unit, DataError>

    /** [seen] is the behavior as the parent opened it; `CONFLICT` if another parent changed it since. */
    suspend fun updateBehavior(item: BehaviorItem, seen: BehaviorItem): Result<Unit, DataError>

    /** Hides the behavior; ledger entries keep their copy of it. */
    suspend fun removeBehavior(familyId: String, behaviorId: String): Result<Unit, DataError>
}
