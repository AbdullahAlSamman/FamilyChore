package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.data.local.ServerInfoTable
import org.aals.family.chore.domain.repository.ServerInfoRepository
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.util.UUID

/** Kept in the database, so the id stays with the families and tokens when the data moves to another computer. */
class SqlServerInfoRepository : ServerInfoRepository {
    override suspend fun getOrCreateServerId(): String = dbQuery {
        ServerInfoTable.selectAll().firstOrNull()?.get(ServerInfoTable.id)
            ?: UUID.randomUUID().toString().also { newId ->
                ServerInfoTable.insert { it[id] = newId }
                Logger.i { "Created server id $newId" }
            }
    }
}
