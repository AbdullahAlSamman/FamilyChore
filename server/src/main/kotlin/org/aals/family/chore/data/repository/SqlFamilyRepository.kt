package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.PinsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.FamilyRepository
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

class SqlFamilyRepository : FamilyRepository {

    override suspend fun createFamily(name: String): Family = dbQuery {
        Logger.d { "Creating family in DB: $name" }
        val familyId = UUID.randomUUID().toString()
        FamiliesTable.insert {
            it[id] = familyId
            it[FamiliesTable.name] = name
        }
        insertDefaultBehaviors(familyId)
        Family(familyId, name)
    }

    override suspend fun getFamily(id: String): Family? = dbQuery {
        FamiliesTable.selectAll().where { FamiliesTable.id eq id }
            .map { it.toFamily() }
            .singleOrNull()
    }

    override suspend fun addUserToFamily(familyId: String, nickname: String, role: UserRole, requiresPin: Boolean): User = dbQuery {
        Logger.d { "Adding user $nickname ($role, requiresPin=$requiresPin) to family $familyId" }
        val userId = UUID.randomUUID().toString()
        UsersTable.insert {
            it[id] = userId
            it[UsersTable.familyId] = familyId
            it[UsersTable.nickname] = nickname
            it[UsersTable.role] = role.name
            it[points] = 0
            it[UsersTable.requiresPin] = requiresPin
        }
        User(userId, familyId, nickname, role, 0, requiresPin)
    }

    override suspend fun updateUserPinRequirement(userId: String, requiresPin: Boolean): Unit = dbQuery {
        Logger.d { "Updating pin requirement for $userId: $requiresPin" }
        UsersTable.update({ UsersTable.id eq userId }) {
            it[UsersTable.requiresPin] = requiresPin
        }
    }

    override suspend fun getUsersInFamily(familyId: String): List<User> = dbQuery {
        UsersTable.selectAll().where { UsersTable.familyId eq familyId }
            .map { it.toUser() }
    }

    override suspend fun getAllFamilies(): List<Family> = dbQuery {
        FamiliesTable.selectAll().map { it.toFamily() }
    }

    override suspend fun getUser(id: String): User? = dbQuery {
        UsersTable.selectAll().where { UsersTable.id eq id }
            .map { it.toUser() }
            .singleOrNull()
    }

    override suspend fun setPin(userId: String, pin: String): Unit = dbQuery {
        Logger.d { "Updating PIN for user: $userId" }
        val exists = PinsTable.selectAll().where { PinsTable.userId eq userId }.any()
        if (exists) {
            PinsTable.update({ PinsTable.userId eq userId }) {
                it[PinsTable.pin] = pin
            }
        } else {
            PinsTable.insert {
                it[PinsTable.userId] = userId
                it[PinsTable.pin] = pin
            }
        }
    }

    override suspend fun verifyPin(userId: String, pin: String): Boolean = dbQuery {
        PinsTable.selectAll().where { (PinsTable.userId eq userId) and (PinsTable.pin eq pin) }
            .any()
    }

    override suspend fun hasPin(userId: String): Boolean = dbQuery {
        PinsTable.selectAll().where { PinsTable.userId eq userId }.any()
    }

    private fun ResultRow.toFamily() = Family(
        id = this[FamiliesTable.id],
        name = this[FamiliesTable.name]
    )

    private fun ResultRow.toUser() = User(
        id = this[UsersTable.id],
        familyId = this[UsersTable.familyId],
        nickname = this[UsersTable.nickname],
        role = UserRole.valueOf(this[UsersTable.role]),
        points = this[UsersTable.points],
        requiresPin = this[UsersTable.requiresPin]
    )
}
