package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.data.local.ServerInfoTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlServerInfoRepositoryTest {

    private val testDir = File("data_test_server_info")

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(ServerInfoTable) }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    @Test
    fun `the id is created once and kept`() = runBlocking {
        val id = SqlServerInfoRepository().getOrCreateServerId()

        assertEquals(id, SqlServerInfoRepository().getOrCreateServerId())
        assertEquals(1, transaction { ServerInfoTable.selectAll().count() })
    }
}
