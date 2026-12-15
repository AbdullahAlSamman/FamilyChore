package org.aals.family.chore.data.repository

import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.data.local.ChoresTable
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SqlChoreRepositoryTest {

    private lateinit var repository: SqlChoreRepository
    private val testDbPath = "data_test_chore"

    @BeforeTest
    fun setUp() {
        File(testDbPath).deleteRecursively()
        File(testDbPath).mkdirs()
        Database.connect(url = "jdbc:sqlite:$testDbPath/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(ChoresTable) }
        repository = SqlChoreRepository()
    }

    @AfterTest
    fun tearDown() {
        File(testDbPath).deleteRecursively()
    }

    private suspend fun createChoreWithProof(): Chore = repository.createChore(
        Chore(
            id = "c1", familyId = "f1", name = "Dishes", description = null, points = 5,
            status = ChoreStatus.PENDING_APPROVAL, assignedTo = "u1", createdBy = "p1",
            createdAt = 1L, updatedAt = 1L, requiresPhotoProof = true, proofFileId = "proof-1"
        )
    )

    @Test
    fun `moving back to PENDING clears proof`() = runBlocking {
        createChoreWithProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.PENDING)
        assertNull(repository.getChoreById("c1")?.proofFileId)
    }

    @Test
    fun `moving back to IN_PROGRESS clears proof`() = runBlocking {
        createChoreWithProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.IN_PROGRESS)
        assertNull(repository.getChoreById("c1")?.proofFileId)
    }

    @Test
    fun `approving keeps proof`() = runBlocking {
        createChoreWithProof()
        repository.updateChoreStatus("c1", "f1", ChoreStatus.APPROVED)
        assertEquals("proof-1", repository.getChoreById("c1")?.proofFileId)
    }
}
