package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.util.toSha256
import org.aals.family.chore.data.local.AuthTokensTable
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.StoredToken
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlAuthTokenRepositoryTest {

    private val testDir = File("data_test_auth_tokens")
    private val families = SqlFamilyRepository()
    private val tokens = SqlAuthTokenRepository(clock = { 42L })

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(FamiliesTable, UsersTable, AuthTokensTable, BehaviorsTable, BehaviorAuditTable) }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    @Test
    fun `device token resolves to its family`() = runBlocking {
        val family = families.createFamily("Smiths")

        val token = tokens.issueDeviceToken(family.id)

        assertEquals(StoredToken.Device(family.id), tokens.resolve(token))
    }

    @Test
    fun `session token resolves to its family and user`() = runBlocking {
        val family = families.createFamily("Smiths")
        val parent = families.addUserToFamily(family.id, "Mom", UserRole.PARENT)

        val token = tokens.issueSessionToken(family.id, parent.id)

        assertEquals(StoredToken.Session(family.id, parent.id), tokens.resolve(token))
    }

    @Test
    fun `unknown token resolves to null`() = runBlocking {
        assertNull(tokens.resolve("not-a-token"))
    }

    @Test
    fun `revoked token no longer resolves and a second revoke reports nothing removed`() = runBlocking {
        val family = families.createFamily("Smiths")
        val token = tokens.issueDeviceToken(family.id)

        assertTrue(tokens.revoke(token))

        assertNull(tokens.resolve(token))
        assertFalse(tokens.revoke(token))
    }

    @Test
    fun `only the hash of the token is stored`() = runBlocking {
        val family = families.createFamily("Smiths")
        val token = tokens.issueDeviceToken(family.id)

        val row = transaction { AuthTokensTable.selectAll().single() }

        assertEquals(token.toSha256(), row[AuthTokensTable.tokenHash])
        assertNotEquals(token, row[AuthTokensTable.tokenHash])
        assertEquals(42L, row[AuthTokensTable.createdAt])
    }

    @Test
    fun `tokens are 32 random url-safe bytes and never repeat`() = runBlocking {
        val family = families.createFamily("Smiths")

        val issued = List(20) { tokens.issueDeviceToken(family.id) }

        assertEquals(issued.size, issued.toSet().size)
        // 32 bytes in unpadded Base64url is 43 characters.
        assertTrue(issued.all { it.length == 43 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } })
    }
}
