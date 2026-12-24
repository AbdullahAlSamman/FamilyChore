package org.aals.family.chore.domain.repository

import org.aals.family.chore.core.domain.model.BehaviorItem

/** Behavior lists of the families. Every change is audited with its actor. */
interface BehaviorRepository {
    /** Behaviors that are not removed, oldest first. */
    suspend fun getBehaviors(familyId: String): List<BehaviorItem>

    /** Also true for a removed one: entries made before the removal may arrive later. */
    suspend fun belongsToFamily(behaviorId: String, familyId: String): Boolean

    suspend fun addBehavior(item: BehaviorItem, actorId: String): AddBehaviorResult

    /** Changes the behavior only if it still is as [seen]; a repeated change counts as done. */
    suspend fun updateBehavior(familyId: String, behaviorId: String, new: BehaviorValues, seen: BehaviorValues, actorId: String): UpdateBehaviorResult

    /** False if the family has no such behavior. */
    suspend fun removeBehavior(familyId: String, behaviorId: String, actorId: String): Boolean
}

/** What a parent can edit. */
data class BehaviorValues(val name: String, val points: Int)

sealed interface UpdateBehaviorResult {
    /** Also for a retry, when the values were already saved. */
    data class Updated(val item: BehaviorItem) : UpdateBehaviorResult

    /** Another parent changed the behavior first: nothing changed. */
    data object ChangedMeanwhile : UpdateBehaviorResult

    /** The family has no such behavior. */
    data object NotFound : UpdateBehaviorResult
}

sealed interface AddBehaviorResult {
    data class Created(val item: BehaviorItem) : AddBehaviorResult

    /** The same id is already in this family (a retry): nothing changed. */
    data class AlreadyAdded(val item: BehaviorItem) : AddBehaviorResult

    /** The family removed this behavior, e.g. before a retry arrived: nothing changed. */
    data object Removed : AddBehaviorResult

    /** The id belongs to another family's behavior: nothing changed. */
    data object IdInUse : AddBehaviorResult
}
