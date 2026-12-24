package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.BehaviorAuditTable
import org.aals.family.chore.data.local.BehaviorsTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.BehaviorValues
import org.aals.family.chore.domain.repository.UpdateBehaviorResult
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SqlBehaviorRepositoryTest {

    private val testDir = File("data_test_behaviors")
    private val repository = SqlBehaviorRepository()
    private val families = SqlFamilyRepository()

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(FamiliesTable, BehaviorsTable, BehaviorAuditTable) }
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun audit(behaviorId: String) = transaction {
        BehaviorAuditTable.selectAll().where { BehaviorAuditTable.behaviorId eq behaviorId }
            .map { Triple(it[BehaviorAuditTable.action], it[BehaviorAuditTable.actorId], it[BehaviorAuditTable.detail]) }
    }

    @Test
    fun `two new families get the four defaults with their own ids`() = runBlocking {
        val first = repository.getBehaviors(families.createFamily("Smiths").id)
        val second = repository.getBehaviors(families.createFamily("Joneses").id)

        assertEquals(BehaviorDefaults.names.toList(), first.map { it.name })
        assertEquals(listOf(10, 15, -10, -20), first.map { it.points })
        assertEquals(8, (first + second).map { it.id }.toSet().size)
        assertEquals(listOf(Triple("CREATED", SYSTEM_ACTOR_ID, "Politeness (10)")), audit(first.first().id))
    }

    @Test
    fun `a family from before the list gets the defaults once and removed ones stay away`() = runBlocking {
        transaction { FamiliesTable.insert { it[id] = "old"; it[name] = "Old" } }

        transaction { insertMissingDefaultBehaviors() }
        repository.getBehaviors("old").forEach { repository.removeBehavior("old", it.id, "p1") }
        transaction { insertMissingDefaultBehaviors() }

        assertEquals(emptyList(), repository.getBehaviors("old"))
    }

    @Test
    fun `a database from before behaviors is upgraded and keeps its entries`() = runBlocking {
        transaction {
            SchemaUtils.drop(BehaviorsTable, BehaviorAuditTable)
            SchemaUtils.create(UsersTable)
            exec(
                "CREATE TABLE transactions (id VARCHAR(50) NOT NULL PRIMARY KEY, family_id VARCHAR(50) NOT NULL, user_id VARCHAR(50) NOT NULL, " +
                    "admin_id VARCHAR(50) NULL, amount INT NOT NULL, \"type\" VARCHAR(20) NOT NULL, \"timestamp\" BIGINT NOT NULL, note VARCHAR(255) NULL)"
            )
            FamiliesTable.insert { it[id] = "old"; it[name] = "Old" }
            exec("INSERT INTO transactions VALUES ('t1', 'old', 'u1', 'p1', 10, 'BONUS', 1, 'Politeness')")
        }

        transaction {
            SchemaUtils.createMissingTablesAndColumns(FamiliesTable, UsersTable, TransactionsTable, BehaviorsTable, BehaviorAuditTable)
            insertMissingDefaultBehaviors()
        }

        assertEquals(
            listOf(Transaction("t1", "old", "u1", "p1", 10, TransactionType.BONUS, 1L, "Politeness")),
            SqlTransactionRepository().getTransactionsForFamily("old")
        )
        assertEquals(4, repository.getBehaviors("old").size)
    }

    @Test
    fun `every change is audited with its actor and old values`() = runBlocking {
        val item = repository.getBehaviors(families.createFamily("Smiths").id).first()

        val seen = BehaviorValues(item.name, item.points)
        repeat(2) { repository.updateBehavior(item.familyId, item.id, BehaviorValues("Kindness", 12), seen, "p1") }
        // Outdated: refused, so not audited.
        assertEquals(
            UpdateBehaviorResult.ChangedMeanwhile,
            repository.updateBehavior(item.familyId, item.id, BehaviorValues("Manners", 10), seen, "p2")
        )
        repository.removeBehavior(item.familyId, item.id, "p2")

        assertEquals(
            listOf(Triple("CHANGED", "p1", "Politeness (10) -> Kindness (12)"), Triple("REMOVED", "p2", "Kindness (12)")),
            audit(item.id).drop(1)
        )
    }

    @Test
    fun `another family cannot change or remove a behavior`() = runBlocking {
        val item = repository.getBehaviors(families.createFamily("Smiths").id).first()
        val other = families.createFamily("Joneses").id

        val seen = BehaviorValues(item.name, item.points)
        assertEquals(UpdateBehaviorResult.NotFound, repository.updateBehavior(other, item.id, BehaviorValues("Kindness", 12), seen, "p2"))
        assertEquals(false, repository.removeBehavior(other, item.id, "p2"))
        assertEquals(item, repository.getBehaviors(item.familyId).first())
    }
}
