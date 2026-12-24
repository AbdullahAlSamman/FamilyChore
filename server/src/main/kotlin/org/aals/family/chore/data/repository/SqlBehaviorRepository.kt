package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.domain.repository.AddBehaviorResult
import org.aals.family.chore.domain.repository.BehaviorRepository
import org.aals.family.chore.domain.repository.BehaviorValues
import org.aals.family.chore.domain.repository.UpdateBehaviorResult
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class SqlBehaviorRepository : BehaviorRepository {

    override suspend fun getBehaviors(familyId: String): List<BehaviorItem> = dbQuery {
        BehaviorsTable.selectAll()
            .where { (BehaviorsTable.familyId eq familyId) and (BehaviorsTable.isRemoved eq false) }
            .orderBy(BehaviorsTable.createdAt to SortOrder.ASC, BehaviorsTable.id to SortOrder.ASC)
            .map { it.toBehaviorItem() }
    }

    override suspend fun belongsToFamily(behaviorId: String, familyId: String): Boolean = dbQuery {
        BehaviorsTable.selectAll()
            .where { (BehaviorsTable.id eq behaviorId) and (BehaviorsTable.familyId eq familyId) }
            .any()
    }

    override suspend fun addBehavior(item: BehaviorItem, actorId: String): AddBehaviorResult = dbQuery {
        val row = BehaviorsTable.selectAll().where { BehaviorsTable.id eq item.id }.singleOrNull()
        val existing = row?.toBehaviorItem()
        when {
            existing == null -> {
                insertBehavior(item, actorId)
                AddBehaviorResult.Created(item)
            }
            existing.familyId == item.familyId ->
                if (row[BehaviorsTable.isRemoved]) AddBehaviorResult.Removed else AddBehaviorResult.AlreadyAdded(existing)
            else -> {
                Logger.w { "Behavior id ${item.id} belongs to another family; refused for family ${item.familyId}" }
                AddBehaviorResult.IdInUse
            }
        }
    }

    override suspend fun updateBehavior(
        familyId: String,
        behaviorId: String,
        new: BehaviorValues,
        seen: BehaviorValues,
        actorId: String
    ): UpdateBehaviorResult = dbQuery {
        val old = findActive(familyId, behaviorId) ?: return@dbQuery UpdateBehaviorResult.NotFound
        val changed = old.copy(name = new.name, points = new.points)
        when {
            changed == old -> UpdateBehaviorResult.Updated(old)
            BehaviorValues(old.name, old.points) != seen -> {
                Logger.w { "Behavior $behaviorId (family $familyId) changed since $actorId opened it; edit refused" }
                UpdateBehaviorResult.ChangedMeanwhile
            }
            else -> {
                BehaviorsTable.update({ BehaviorsTable.id eq behaviorId }) {
                    it[name] = new.name
                    it[points] = new.points
                }
                recordBehaviorAudit(changed, actorId, BehaviorAuditAction.CHANGED, "${old.name} (${old.points}) -> ${new.name} (${new.points})")
                UpdateBehaviorResult.Updated(changed)
            }
        }
    }

    override suspend fun removeBehavior(familyId: String, behaviorId: String, actorId: String): Boolean = dbQuery {
        val item = findActive(familyId, behaviorId) ?: return@dbQuery false
        BehaviorsTable.update({ BehaviorsTable.id eq behaviorId }) { it[isRemoved] = true }
        recordBehaviorAudit(item, actorId, BehaviorAuditAction.REMOVED, "${item.name} (${item.points})")
        true
    }

    private fun findActive(familyId: String, behaviorId: String): BehaviorItem? = BehaviorsTable.selectAll()
        .where { (BehaviorsTable.id eq behaviorId) and (BehaviorsTable.familyId eq familyId) and (BehaviorsTable.isRemoved eq false) }
        .singleOrNull()
        ?.toBehaviorItem()

    private fun ResultRow.toBehaviorItem() = BehaviorItem(
        id = this[BehaviorsTable.id],
        familyId = this[BehaviorsTable.familyId],
        name = this[BehaviorsTable.name],
        points = this[BehaviorsTable.points],
        createdAt = this[BehaviorsTable.createdAt]
    )
}

/** Call inside the DB transaction that creates the family, so it never exists without its behaviors. */
internal fun insertDefaultBehaviors(familyId: String) {
    BehaviorDefaults.create(familyId, System.currentTimeMillis()).forEach { insertBehavior(it, SYSTEM_ACTOR_ID) }
}

/** Gives families from before the behavior list its defaults. Removed behaviors count, so they never come back. */
internal fun insertMissingDefaultBehaviors() {
    val served = BehaviorsTable.selectAll().map { it[BehaviorsTable.familyId] }.toSet()
    FamiliesTable.selectAll().map { it[FamiliesTable.id] }.filter { it !in served }.forEach { familyId ->
        Logger.i { "Adding the default behaviors to family $familyId" }
        insertDefaultBehaviors(familyId)
    }
}

private fun insertBehavior(item: BehaviorItem, actorId: String) {
    BehaviorsTable.insert {
        it[id] = item.id
        it[familyId] = item.familyId
        it[name] = item.name
        it[points] = item.points
        it[createdAt] = item.createdAt
    }
    recordBehaviorAudit(item, actorId, BehaviorAuditAction.CREATED, "${item.name} (${item.points})")
}

internal enum class BehaviorAuditAction { CREATED, CHANGED, REMOVED }

private fun recordBehaviorAudit(item: BehaviorItem, actorId: String, action: BehaviorAuditAction, detail: String) {
    BehaviorAuditTable.insert {
        it[id] = UUID.randomUUID().toString()
        it[familyId] = item.familyId
        it[behaviorId] = item.id
        it[BehaviorAuditTable.actorId] = actorId
        it[BehaviorAuditTable.action] = action.name
        it[BehaviorAuditTable.detail] = detail
        it[createdAt] = System.currentTimeMillis()
    }
    Logger.i { "Behavior ${item.id} (family ${item.familyId}) $action by $actorId: $detail" }
}
