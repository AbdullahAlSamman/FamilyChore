package org.aals.family.chore.auth

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.data.local.AuthTokensTable
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.PinsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.data.repository.SqlAuthTokenRepository
import org.aals.family.chore.data.repository.SqlFamilyRepository
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * Route-test families with fixed ids: `f1` (parent `p1`, children `u1` and `u2`) and `f2` (parent `p2`, child `v1`),
 * plus tokens for them. Create [TABLES] first, then call [insert].
 */
class TestFamilies {
    val tokens = SqlAuthTokenRepository()
    val families = SqlFamilyRepository()

    fun insert() = transaction {
        listOf("f1" to "Smiths", "f2" to "Joneses").forEach { (id, name) ->
            FamiliesTable.insert {
                it[FamiliesTable.id] = id
                it[FamiliesTable.name] = name
            }
        }
        listOf(
            Triple("p1", "f1", UserRole.PARENT),
            Triple("u1", "f1", UserRole.CHILD),
            Triple("u2", "f1", UserRole.CHILD),
            Triple("p2", "f2", UserRole.PARENT),
            Triple("v1", "f2", UserRole.CHILD),
        ).forEach { (id, familyId, role) ->
            UsersTable.insert {
                it[UsersTable.id] = id
                it[UsersTable.familyId] = familyId
                it[nickname] = id
                it[UsersTable.role] = role.name
            }
        }
    }

    /** Session of [userId]; its family is looked up from the fixed ids above. */
    fun session(userId: String): String = runBlocking {
        tokens.issueSessionToken(if (userId in setOf("p2", "v1")) "f2" else "f1", userId)
    }

    fun device(familyId: String = "f1"): String = runBlocking { tokens.issueDeviceToken(familyId) }

    companion object {
        val TABLES: Array<Table> = arrayOf(FamiliesTable, UsersTable, PinsTable, AuthTokensTable, BehaviorsTable, BehaviorAuditTable)
    }
}
