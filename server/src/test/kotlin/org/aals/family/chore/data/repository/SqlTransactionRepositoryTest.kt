package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlTransactionRepositoryTest {

    private lateinit var repository: SqlTransactionRepository
    private val testDbPath = "data_test_tx"

    @BeforeTest
    fun setUp() {
        File(testDbPath).deleteRecursively()
        File(testDbPath).mkdirs()
        Database.connect(url = "jdbc:sqlite:$testDbPath/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(UsersTable, TransactionsTable) }
        repository = SqlTransactionRepository()
    }

    @AfterTest
    fun tearDown() {
        File(testDbPath).deleteRecursively()
    }

    private fun tx(id: String, familyId: String, userId: String) = Transaction(
        id = id, familyId = familyId, userId = userId, adminId = null,
        amount = 10, type = TransactionType.BONUS, timestamp = 1L
    )

    @Test
    fun `getTransactionsForUser is scoped to family`() = runBlocking {
        repository.addTransaction(tx("t1", "famA", "u1"))
        repository.addTransaction(tx("t2", "famB", "u1"))

        assertEquals(listOf("t1"), repository.getTransactionsForUser("u1", "famA").map { it.id })
        assertEquals(emptyList(), repository.getTransactionsForUser("u1", "famC"))
    }
}
