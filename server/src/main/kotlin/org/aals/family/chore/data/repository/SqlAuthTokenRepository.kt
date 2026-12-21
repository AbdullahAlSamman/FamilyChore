package org.aals.family.chore.data.repository

import co.touchlab.kermit.Logger
import org.aals.family.chore.core.domain.util.toSha256
import org.aals.family.chore.data.local.AuthTokensTable
import org.aals.family.chore.data.local.DatabaseFactory.dbQuery
import org.aals.family.chore.domain.repository.AuthTokenRepository
import org.aals.family.chore.domain.repository.StoredToken
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.security.SecureRandom
import java.util.Base64

class SqlAuthTokenRepository(
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) : AuthTokenRepository {

    override suspend fun issueDeviceToken(familyId: String): String = issue(KIND_DEVICE, familyId, userId = null)

    override suspend fun issueSessionToken(familyId: String, userId: String): String =
        issue(KIND_SESSION, familyId, userId)

    override suspend fun resolve(token: String): StoredToken? = dbQuery {
        AuthTokensTable.selectAll().where { AuthTokensTable.tokenHash eq token.toSha256() }
            .singleOrNull()
            ?.let { row ->
                val familyId = row[AuthTokensTable.familyId]
                val userId = row[AuthTokensTable.userId]
                when (row[AuthTokensTable.kind]) {
                    KIND_DEVICE -> StoredToken.Device(familyId)
                    KIND_SESSION -> userId?.let { StoredToken.Session(familyId, it) }
                    else -> null
                }
            }
    }

    override suspend fun revoke(token: String): Boolean = dbQuery {
        AuthTokensTable.deleteWhere { tokenHash eq token.toSha256() } > 0
    }

    private suspend fun issue(kind: String, familyId: String, userId: String?): String {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        dbQuery {
            AuthTokensTable.insert {
                it[tokenHash] = token.toSha256()
                it[AuthTokensTable.kind] = kind
                it[AuthTokensTable.familyId] = familyId
                it[AuthTokensTable.userId] = userId
                it[createdAt] = clock()
            }
        }
        Logger.i { "Issued $kind token for family $familyId${userId?.let { ", user $it" } ?: ""}" }
        return token
    }

    private companion object {
        const val TOKEN_BYTES = 32
        const val KIND_DEVICE = "DEVICE"
        const val KIND_SESSION = "SESSION"
    }
}
