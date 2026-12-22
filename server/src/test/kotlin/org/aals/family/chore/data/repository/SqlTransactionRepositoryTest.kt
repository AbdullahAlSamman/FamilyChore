package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.AddTransactionResult
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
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

    private fun insertUser(id: String, familyId: String) = transaction {
        UsersTable.insert {
            it[UsersTable.id] = id
            it[UsersTable.familyId] = familyId
            it[UsersTable.nickname] = "Kid"
            it[UsersTable.role] = "CHILD"
            it[UsersTable.points] = 0
        }
    }

    private fun pointsOf(userId: String): Int = transaction {
        UsersTable.selectAll().where { UsersTable.id eq userId }.single()[UsersTable.points]
    }

    @Test
    fun `the same transaction sent twice is recorded once and changes the points once`() = runBlocking {
        insertUser("u1", "famA")

        assertEquals(AddTransactionResult.Created, repository.addTransaction(tx("t1", "famA", "u1")))
        assertEquals(AddTransactionResult.AlreadyRecorded, repository.addTransaction(tx("t1", "famA", "u1")))

        assertEquals(listOf("t1"), repository.getTransactionsForFamily("famA").map { it.id })
        assertEquals(10, pointsOf("u1"))
    }

    @Test
    fun `a transaction id of another family is refused and changes nothing`() = runBlocking {
        insertUser("u1", "famA")
        repository.addTransaction(tx("t1", "famB", "u9"))

        assertEquals(AddTransactionResult.IdInUse, repository.addTransaction(tx("t1", "famA", "u1")))

        assertEquals(emptyList(), repository.getTransactionsForFamily("famA"))
        assertEquals(0, pointsOf("u1"))
    }

    @Test
    fun `points change only for a user of the transaction's family`() = runBlocking {
        insertUser("u1", "famA")

        repository.addTransaction(tx("t1", "famB", "u1"))

        assertEquals(0, pointsOf("u1"))
    }
}
