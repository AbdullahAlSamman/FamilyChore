package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ProofOutcome
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
        transaction { SchemaUtils.create(ChoresTable, ChoreProofsTable) }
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
                createdAt = 1L, updatedAt = 1L, requiresPhotoProof = true, proofFileId = proofFileId
            )
        )

    /** Pending chore + one uploaded proof: status is PENDING_APPROVAL with a SUBMITTED history row. */
    private suspend fun submitProof(fileId: String = "f1/c1/proof-1.jpg") {
        assertTrue(repository.updateChoreProof("c1", "f1", fileId))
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
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING, adminId = "p1"))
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
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING)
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
        repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, adminId = "p1")
        val chore = chore()
        assertEquals("f1/c1/proof-1.jpg", chore.proofFileId)
        assertEquals(ProofOutcome.APPROVED, chore.proofs.single().outcome)
    }

    @Test
    fun `rejecting marks the proof REJECTED`() = runBlocking {
        createChore()
        submitProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.REJECTED, adminId = "p1")
        assertEquals(ProofOutcome.REJECTED, chore().proofs.single().outcome)
    }

    @Test
    fun `same-status update keeps the proof`() = runBlocking {
        createChore(status = ChoreStatus.PENDING, proofFileId = "f1/c1/legacy.jpg")
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING))
        assertEquals("f1/c1/legacy.jpg", chore().proofFileId)
    }

    @Test
    fun `forward move PENDING to IN_PROGRESS keeps the proof`() = runBlocking {
        createChore(status = ChoreStatus.PENDING, proofFileId = "f1/c1/legacy.jpg")
        assertTrue(repository.updateChoreStatus("c1", "f1", ChoreStatus.IN_PROGRESS))
        assertEquals("f1/c1/legacy.jpg", chore().proofFileId)
    }

    @Test
    fun `moving back from review to IN_PROGRESS clears the pointer`() = runBlocking {
        createChore(status = ChoreStatus.PENDING_APPROVAL, proofFileId = "f1/c1/legacy.jpg")
        repository.updateChoreStatus("c1", "f1", ChoreStatus.IN_PROGRESS)
        assertNull(chore().proofFileId)
    }

    @Test
    fun `stale expected status does not update or touch history`() = runBlocking {
        createChore()
        submitProof()
        assertFalse(repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED, expectedStatus = ChoreStatus.PENDING))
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
}
