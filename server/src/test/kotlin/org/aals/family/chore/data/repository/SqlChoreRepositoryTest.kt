package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.FamiliesTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.local.UsersTable
import org.aals.family.chore.domain.repository.ChoreIconChange
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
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
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlChoreRepositoryTest {

    private lateinit var repository: SqlChoreRepository
    private val testDbPath = "data_test_chore"

    @BeforeTest
    fun setUp() {
        File(testDbPath).deleteRecursively()
        File(testDbPath).mkdirs()
        Database.connect(url = "jdbc:sqlite:$testDbPath/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(FamiliesTable, UsersTable, TransactionsTable, ChoresTable, ChoreProofsTable, ChoreAuditTable) }
        repository = SqlChoreRepository()
    }

    @AfterTest
    fun tearDown() {
        File(testDbPath).deleteRecursively()
    }

    private suspend fun createChore(status: ChoreStatus = ChoreStatus.PENDING, proofFileId: String? = null): Chore =
        repository.createChore(
            Chore(
                id = "c1", familyId = "f1", name = "Dishes", description = null, points = 5,
                status = status, assignedTo = "u1", createdBy = "p1",
                createdAt = 1L, updatedAt = 1L, requiresPhotoProof = true, proofFileId = proofFileId, penalty = 3
            ),
            actorId = "p1"
        )

    /** Pending chore + one uploaded proof: status is PENDING_APPROVAL with a SUBMITTED history row. */
    private suspend fun submitProof(fileId: String = "f1/c1/proof-1.jpg") {
        assertTrue(repository.updateChoreProof("c1", "f1", fileId, "u1"))
    }

    private suspend fun chore() = repository.getChoreById("c1")!!

    @Test
    fun `uploading a proof records a submitted history row and the current pointer`() = runBlocking {
        createChore()
        submitProof()
        val chore = chore()
        assertEquals(ChoreStatus.PENDING_APPROVAL, chore.status)
        assertEquals("f1/c1/proof-1.jpg", chore.proofFileId)
        assertEquals(listOf(ProofOutcome.SUBMITTED), chore.proofs.map { it.outcome })
    }

    @Test
    fun `declining clears the pointer but keeps the proof as DECLINED history`() = runBlocking {
        createChore()
        submitProof()
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, actorId = "p1"))
        val chore = chore()
        assertNull(chore.proofFileId)
        assertEquals(1, chore.proofs.size)
        assertEquals(ProofOutcome.DECLINED, chore.proofs.single().outcome)
        assertTrue(repository.isProofOfChore("c1", "f1", "f1/c1/proof-1.jpg"))
    }

    @Test
    fun `resubmitting after a decline keeps both submissions newest first`() = runBlocking {
        createChore()
        submitProof("f1/c1/first.jpg")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, "p1")
        Thread.sleep(2) // distinct upload timestamps
        submitProof("f1/c1/second.jpg")
        val chore = chore()
        assertEquals("f1/c1/second.jpg", chore.proofFileId)
        assertEquals(listOf("f1/c1/second.jpg", "f1/c1/first.jpg"), chore.proofs.map { it.fileId })
        assertEquals(listOf(ProofOutcome.SUBMITTED, ProofOutcome.DECLINED), chore.proofs.map { it.outcome })
    }

    @Test
    fun `approving keeps the pointer and marks the proof APPROVED`() = runBlocking {
        createChore()
        submitProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, actorId = "p1")
        val chore = chore()
        assertEquals("f1/c1/proof-1.jpg", chore.proofFileId)
        assertEquals(ProofOutcome.APPROVED, chore.proofs.single().outcome)
    }

    @Test
    fun `rejecting marks the proof REJECTED`() = runBlocking {
        createChore()
        submitProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.REJECTED, actorId = "p1")
        assertEquals(ProofOutcome.REJECTED, chore().proofs.single().outcome)
    }

    @Test
    fun `same-status update keeps the proof`() = runBlocking {
        createChore(status = ChoreStatus.PENDING, proofFileId = "f1/c1/legacy.jpg")
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, "p1"))
        assertEquals("f1/c1/legacy.jpg", chore().proofFileId)
    }

    @Test
    fun `forward move PENDING to IN_PROGRESS keeps the proof`() = runBlocking {
        createChore(status = ChoreStatus.PENDING, proofFileId = "f1/c1/legacy.jpg")
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.IN_PROGRESS, "p1"))
        assertEquals("f1/c1/legacy.jpg", chore().proofFileId)
    }

    @Test
    fun `moving back from review to IN_PROGRESS clears the pointer`() = runBlocking {
        createChore(status = ChoreStatus.PENDING_APPROVAL, proofFileId = "f1/c1/legacy.jpg")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.IN_PROGRESS, "p1")
        assertNull(chore().proofFileId)
    }

    @Test
    fun `stale expected status does not update or touch history`() = runBlocking {
        createChore()
        submitProof()
        assertFalse(repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p1", expectedStatus = ChoreStatus.PENDING))
        val chore = chore()
        assertEquals(ChoreStatus.PENDING_APPROVAL, chore.status)
        assertEquals(ProofOutcome.SUBMITTED, chore.proofs.single().outcome)
    }

    @Test
    fun `isProofOfChore accepts legacy pointer and refuses other files and other families`() = runBlocking {
        createChore(status = ChoreStatus.PENDING_APPROVAL, proofFileId = "f1/c1/legacy.jpg")
        assertTrue(repository.isProofOfChore("c1", "f1", "f1/c1/legacy.jpg"))
        assertFalse(repository.isProofOfChore("c1", "f1", "f1/c1/icon.png"))
        assertFalse(repository.isProofOfChore("c1", "f2", "f1/c1/legacy.jpg"))
    }

    // Ledger: the points are stored with the decision

    /** `u1` in the chore's family and, sharing nothing but the table, a child of another family. */
    private fun insertChildren() = transaction {
        listOf("u1" to "f1", "v1" to "f2").forEach { (userId, family) ->
            UsersTable.insert {
                it[id] = userId
                it[familyId] = family
                it[nickname] = userId
                it[role] = "CHILD"
            }
        }
    }

    private fun pointsOf(userId: String): Int = transaction {
        UsersTable.selectAll().where { UsersTable.id eq userId }.single()[UsersTable.points]
    }

    private suspend fun ledger() = SqlTransactionRepository().getTransactionsForFamily("f1")

    @Test
    fun `an approval records the points once also when it is sent again`() = runBlocking {
        insertChildren()
        createChore(status = ChoreStatus.PENDING_APPROVAL)

        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p1"))
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p1"))

        val entry = ledger().single()
        assertEquals(
            Transaction("c1", "f1", "u1", "p1", 5, TransactionType.BONUS, entry.timestamp, "Chore Approved: Dishes"),
            entry
        )
        assertEquals(5, pointsOf("u1"))
        assertEquals(0, pointsOf("v1"))
    }

    @Test
    fun `a parent's rejection records the penalty`() = runBlocking {
        insertChildren()
        createChore(status = ChoreStatus.PENDING_APPROVAL)

        repository.updateChoreStatus("c1", "f1", ChoreStatus.REJECTED, "p1")

        val entry = ledger().single()
        assertEquals(-3 to TransactionType.PENALTY, entry.amount to entry.type)
        assertEquals(-3, pointsOf("u1"))
    }

    @Test
    fun `the system's rejection and a decline take no points`() = runBlocking {
        insertChildren()
        createChore(status = ChoreStatus.PENDING_APPROVAL)
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, "p1")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.REJECTED, SYSTEM_ACTOR_ID)

        assertEquals(emptyList(), ledger())
        assertEquals(0, pointsOf("u1"))
    }

    @Test
    fun `a failed ledger write undoes the approval`() = runBlocking {
        createChore(status = ChoreStatus.PENDING_APPROVAL)
        transaction { SchemaUtils.drop(TransactionsTable) }

        assertTrue(runCatching { repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p1") }.isFailure)

        assertEquals(ChoreStatus.PENDING_APPROVAL, chore().status)
        assertEquals(listOf("CREATED"), audit().map { it.action })
    }

    // Audit

    private data class AuditRow(val actor: String, val action: String, val from: String?, val to: String?, val detail: String?)

    private fun audit(): List<AuditRow> = transaction {
        ChoreAuditTable.selectAll().where { ChoreAuditTable.choreId eq "c1" }.map {
            assertEquals("f1", it[ChoreAuditTable.familyId])
            AuditRow(
                it[ChoreAuditTable.actorId], it[ChoreAuditTable.action], it[ChoreAuditTable.fromStatus],
                it[ChoreAuditTable.toStatus], it[ChoreAuditTable.detail]
            )
        }
    }

    @Test
    fun `every change of a chore is audited with its actor`() = runBlocking {
        createChore()
        repository.updateChoreIcon("c1", "f1", "bundled:clean", "p1")
        repository.updateChoreIcon("c1", "f1", "new.jpg", "p2")
        submitProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p2")

        assertEquals(
            listOf(
                AuditRow("p1", "CREATED", null, "PENDING", null),
                AuditRow("p1", "ICON_CHANGED", null, null, "none -> bundled:clean"),
                AuditRow("p2", "ICON_CHANGED", null, null, "bundled:clean -> new.jpg"),
                AuditRow("u1", "PROOF_SUBMITTED", "PENDING", "PENDING_APPROVAL", "f1/c1/proof-1.jpg"),
                AuditRow("p2", "STATUS_CHANGED", "PENDING_APPROVAL", "APPROVED", null),
            ),
            audit()
        )
    }

    @Test
    fun `a submission sent by a parent's session names the child it was for`() = runBlocking {
        createChore()

        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING_APPROVAL, "p1")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, "p1")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING_APPROVAL, "u1")

        assertEquals(
            listOf(
                AuditRow("p1", "STATUS_CHANGED", "PENDING", "PENDING_APPROVAL", "on behalf of u1"),
                AuditRow("p1", "STATUS_CHANGED", "PENDING_APPROVAL", "PENDING", null),
                AuditRow("u1", "STATUS_CHANGED", "PENDING", "PENDING_APPROVAL", null),
            ),
            audit().drop(1)
        )
    }

    @Test
    fun `a change that does not happen is not audited`() = runBlocking {
        createChore(status = ChoreStatus.PENDING_APPROVAL)

        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING_APPROVAL, "u1") // same status
        repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, "p1", expectedStatus = ChoreStatus.PENDING)
        assertNull(repository.updateChoreIcon("c1", "f2", "other.jpg", "p2")) // another family
        assertFalse(repository.updateChoreProof("c1", "f1", "f1/c1/late.jpg", "u1")) // already submitted

        assertEquals(listOf("CREATED"), audit().map { it.action })
    }

    @Test
    fun `a template's new picture is audited on each instance that takes it`() = runBlocking {
        val template = createChore()
        repository.updateChoreIcon("c1", "f1", "old.jpg", "p1")
        listOf("i1" to null, "i2" to "old.jpg", "own" to "bundled:clean").forEach { (id, icon) ->
            repository.createChore(template.copy(id = id, parentChoreId = "c1", iconName = icon), "system")
        }

        val change = repository.updateChoreIcon("c1", "f1", "new.jpg", "p1")

        assertEquals(ChoreIconChange("old.jpg", setOf("c1", "i1", "i2")), change)
        val changes = transaction {
            ChoreAuditTable.selectAll().where { (ChoreAuditTable.action eq "ICON_CHANGED") and (ChoreAuditTable.choreId neq "c1") }
                .map { Triple(it[ChoreAuditTable.choreId], it[ChoreAuditTable.actorId], it[ChoreAuditTable.detail]) }
        }
        assertEquals(setOf(Triple("i1", "p1", "none -> new.jpg"), Triple("i2", "p1", "old.jpg -> new.jpg")), changes.toSet())
        assertEquals("bundled:clean", repository.getChoreById("own")!!.iconName)
    }

    @Test
    fun `an icon change that fails on an instance changes nothing so a retry repairs it`() = runBlocking {
        val template = createChore()
        repository.createChore(template.copy(id = "i1", parentChoreId = "c1"), "system")
        transaction {
            exec("CREATE TRIGGER refuse_instance BEFORE UPDATE ON ${ChoresTable.tableName} WHEN NEW.id = 'i1' BEGIN SELECT RAISE(ABORT, 'refused'); END")
        }

        assertFails { repository.updateChoreIcon("c1", "f1", "bundled:laundry", "p1") }
        assertNull(repository.getChoreById("c1")!!.iconName)

        transaction { exec("DROP TRIGGER refuse_instance") }
        repository.updateChoreIcon("c1", "f1", "bundled:laundry", "p1")
        assertEquals("bundled:laundry", repository.getChoreById("i1")!!.iconName)
    }
}
