package org.aals.family.chore.core.data.repository

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.local.dao.TransactionDao
import org.aals.family.chore.core.data.local.entity.SyncState
import org.aals.family.chore.core.data.local.entity.TransactionEntity
import org.aals.family.chore.core.data.remote.TransactionDataSource
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.usecase.giveBackTransaction
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.BeforeTest
import kotlin.test.Test

class TransactionRepositoryImplTest {

    private lateinit var repository: TransactionRepositoryImpl
    private lateinit var dao: FakeTransactionDao
    private lateinit var dataSource: FakeTransactionDataSource
    private lateinit var tokenStorage: FakeTokenStorage
    private lateinit var choreDao: FakeChoreDao
    private val logger = Logger.withTag("Test")

    @BeforeTest
    fun setup() {
        dao = FakeTransactionDao()
        dataSource = FakeTransactionDataSource()
        tokenStorage = FakeTokenStorage()
        tokenStorage.signIn("p1")
        choreDao = FakeChoreDao()
        repository = TransactionRepositoryImpl(dao, choreDao, dataSource, tokenStorage, logger)
    }

    @Test
    fun `getTransactionsForUser maps entities to domain models`() = runTest {
        val userId = "user1"
        val familyId = "family1"
        val entity = TransactionEntity(
            id = "t1",
            familyId = familyId,
            userId = userId,
            adminId = null,
            amount = 10,
            type = TransactionType.CHORE,
            timestamp = 123456L,
            note = "Well done"
        )
        dao.transactionsFlow = flowOf(listOf(entity))

        repository.getTransactionsForUser(userId).test {
            val transactions = awaitItem()
            assertThat(transactions.size).isEqualTo(1)
            assertThat(transactions[0].id).isEqualTo("t1")
            assertThat(transactions[0].amount).isEqualTo(10)
            // Flow from Room doesn't complete, but Turbine 1.x might wait for more.
            // In Room KMP, it's a hot flow.
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `addTransaction inserts into local dao and pushes to data source`() = runTest {
        val transaction = Transaction(
            id = "t1",
            familyId = "f1",
            userId = "u1",
            adminId = null,
            amount = 10,
            type = TransactionType.CHORE,
            timestamp = 123L
        )

        val result = repository.addTransaction(transaction)

        assertThat(result is Result.Success).isEqualTo(true)
        assertThat(dao.insertedTransactions.size).isEqualTo(1)
        assertThat(dao.insertedTransactions[0].id).isEqualTo("t1")
        assertThat(dataSource.pushedTransactions.size).isEqualTo(1)
        assertThat(dataSource.pushedTransactions[0].id).isEqualTo("t1")
    }

    private fun tx(id: String, timestamp: Long = 1L, amount: Int = 10) = Transaction(
        id = id, familyId = "f1", userId = "u1", adminId = "p1",
        amount = amount, type = TransactionType.BONUS, timestamp = timestamp
    )

    @Test
    fun `a transaction the server cannot receive is kept - queued and reported as saved`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE

        val result = repository.addTransaction(tx("t1"))

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `the next sync sends queued transactions oldest first - then pulls`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("late", timestamp = 20L))
        repository.addTransaction(tx("early", timestamp = 10L))
        dataSource.addError = null
        dataSource.pushedTransactions.clear()

        val result = repository.syncTransactions("f1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dataSource.pushedTransactions.map { it.id }).isEqualTo(listOf("early", "late"))
        assertThat(dao.rows.values.map { it.syncState }.toSet()).isEqualTo(setOf(SyncState.SYNCED.name))
        assertThat(dataSource.getCalls).isEqualTo(1)
    }

    private val deduction = Transaction(
        "d1", "f1", "u1", "p1", -5, TransactionType.PENALTY, 10L, "Lying", behaviorId = "b1", comment = "About homework"
    )
    private val giveBack = giveBackTransaction(deduction, "p1", null, 20L)!!

    @Test
    fun `behavior details survive saving and sending`() = runTest {
        repository.addTransaction(deduction)

        assertThat(dao.rows.getValue("d1").toDomain()).isEqualTo(deduction)
        assertThat(dataSource.pushedTransactions.single()).isEqualTo(deduction)
    }

    @Test
    fun `points given back wait until their deduction is sent`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(deduction)
        dataSource.addError = null
        dataSource.pushedTransactions.clear()

        assertThat(repository.addTransaction(giveBack)).isEqualTo(Result.Success(Unit))
        assertThat(dataSource.pushedTransactions).isEqualTo(emptyList())

        repository.syncTransactions("f1")
        assertThat(dataSource.pushedTransactions.map { it.id }).isEqualTo(listOf("d1", giveBack.id))
    }

    @Test
    fun `points given back by another parent wait for the deduction's own parent`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(deduction)
        dataSource.addError = null
        dataSource.pushedTransactions.clear()
        tokenStorage.signIn("p2")

        repository.addTransaction(giveBack.copy(adminId = "p2"))
        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions).isEqualTo(emptyList())
        assertThat(dao.rows.getValue(giveBack.id).syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `points given back for a sent deduction are sent at once`() = runTest {
        repository.addTransaction(deduction)
        repository.addTransaction(giveBack)

        assertThat(dataSource.pushedTransactions.map { it.id }).isEqualTo(listOf("d1", giveBack.id))
    }

    @Test
    fun `another parent's queued transactions wait for them`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("mine"))
        tokenStorage.signIn("p2")
        repository.addTransaction(tx("theirs").copy(adminId = "p2"))
        dataSource.addError = null
        dataSource.pushedTransactions.clear()
        tokenStorage.signIn("p1")

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.map { it.id }).isEqualTo(listOf("mine"))
        assertThat(dao.rows.getValue("theirs").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `with no one signed in queued transactions are kept unsent`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("t1"))
        dataSource.addError = null
        dataSource.pushedTransactions.clear()
        tokenStorage.clearAuth()

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions).isEqualTo(emptyList())
        assertThat(dataSource.getCalls).isEqualTo(0)
        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `signing out during a sync keeps the batch on the session it started with`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("t1", timestamp = 1L))
        repository.addTransaction(tx("t2", timestamp = 2L))
        dataSource.addError = null
        dataSource.sessionTokens.clear()
        tokenStorage.saveDeviceToken("device")
        dataSource.onAdd = { tokenStorage.clearAuth() }

        repository.syncTransactions("f1")

        assertThat(dataSource.sessionTokens).isEqualTo(listOf("session-p1", "session-p1"))
    }

    @Test
    fun `a transaction refused only because the session ended stays queued`() = runTest {
        dataSource.addError = DataError.Network.UNAUTHORIZED

        val result = repository.addTransaction(tx("t1"))

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a transaction added after signing out waits unsent`() = runTest {
        tokenStorage.clearAuth()

        val result = repository.addTransaction(tx("t1"))

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dataSource.pushedTransactions).isEqualTo(emptyList())
        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a sync while the server is still down keeps the transaction queued`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("t1"))

        repository.syncTransactions("f1")

        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a pull the device cannot store is returned as an error`() = runTest {
        dao.insertError = IllegalStateException("disk full")

        assertThat(repository.syncTransactions("f1")).isEqualTo(Result.Error(DataError.Local.UNKNOWN))
    }

    @Test
    fun `a queued transaction the server refuses is removed and reported`() = runTest {
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("t1", amount = -5))
        dataSource.addError = DataError.Network.CONFLICT

        repository.refusedChanges.test {
            repository.syncTransactions("f1")

            assertThat(awaitItem()).isEqualTo(RefusedChange.PointsEntry("f1", -5))
        }
        assertThat(dao.rows.containsKey("t1")).isEqualTo(false)
    }

    @Test
    fun `a transaction refused at once is removed - reported and returned as the error`() = runTest {
        dataSource.addError = DataError.Network.VALIDATION_ERROR

        repository.refusedChanges.test {
            val result = repository.addTransaction(tx("t1"))

            assertThat(result).isEqualTo(Result.Error(DataError.Network.VALIDATION_ERROR))
            assertThat(awaitItem()).isEqualTo(RefusedChange.PointsEntry("f1", 10))
        }
        assertThat(dao.rows.containsKey("t1")).isEqualTo(false)
    }

    @Test
    fun `offline mode saves the transaction as synced and never sends it`() = runTest {
        tokenStorage.setOfflineMode(true)

        repository.addTransaction(tx("t1"))
        repository.syncTransactions("f1")

        assertThat(dao.rows.getValue("t1").syncState).isEqualTo(SyncState.SYNCED.name)
        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dataSource.getCalls).isEqualTo(0)
    }

    private fun choreRow(status: ChoreStatus, syncState: SyncState) = ChoreEntity(
        id = "c1", familyId = "f1", name = "Dishes", description = null, points = 10, status = status.name,
        assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L, syncState = syncState.name
    )

    private val awaitsApproval = ChoreStatusConfirmation("c1", ChoreStatus.APPROVED)

    @Test
    fun `a bonus for an approval still queued waits and is not sent`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))

        val result = repository.addTransaction(tx("bonus"), awaitsApproval)
        repository.syncTransactions("f1")

        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.getValue("bonus").syncState).isEqualTo(SyncState.PENDING_CREATE.name)
    }

    @Test
    fun `a confirmed bonus is kept and never sent - the server records its own`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))
        repository.addTransaction(tx("c1"), awaitsApproval)
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        dataSource.getError = DataError.Network.REQUEST_TIMEOUT // a failed pull proves nothing

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a decision's points the server did not record are removed by the next pull`() = runTest {
        // The server's chore job had already rejected the chore, which takes no points.
        choreDao.upsertChore(choreRow(ChoreStatus.REJECTED, SyncState.SYNCED))
        repository.addTransaction(tx("award"))
        repository.addTransaction(tx("c1", amount = -3), ChoreStatusConfirmation("c1", ChoreStatus.REJECTED))
        dataSource.serverTransactions = listOf(tx("award"))

        repository.syncTransactions("f1")

        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("award"))
    }

    @Test
    fun `a decision's points the server did not record are removed also when a child is signed in`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.REJECTED, SyncState.SYNCED))
        repository.addTransaction(tx("c1", amount = -3), ChoreStatusConfirmation("c1", ChoreStatus.REJECTED))
        tokenStorage.signIn("u1")

        repository.syncTransactions("f1")

        assertThat(dao.rows.isEmpty()).isEqualTo(true)
        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
    }

    @Test
    fun `a child's pull keeps a sibling's points until someone who can see them pulls`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        repository.addTransaction(tx("c1"), awaitsApproval)
        tokenStorage.signIn("u2") // gets only their own entries: none

        repository.syncTransactions("f1")
        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("c1"))

        tokenStorage.signIn("p1")
        repository.syncTransactions("f1") // the whole family's, and the server has no such entry
        assertThat(dao.rows.isEmpty()).isEqualTo(true)
    }

    @Test
    fun `a late message with an older chore status does not cancel a new bonus`() = runTest {
        // The approval was confirmed, then the socket delivered the submission before it.
        choreDao.upsertChore(choreRow(ChoreStatus.PENDING_APPROVAL, SyncState.SYNCED))

        val result = repository.addTransaction(tx("c1"), awaitsApproval)
        assertThat(result).isEqualTo(Result.Success(Unit))
        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("c1"))

        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        dataSource.serverTransactions = listOf(tx("c1"))
        repository.syncTransactions("f1")

        assertThat(dao.rows.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `the server's entry replaces the local copy of a bonus`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        repository.addTransaction(tx("c1", timestamp = 1L), awaitsApproval)
        dataSource.serverTransactions = listOf(tx("c1", timestamp = 9L))

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.values.map { it.toDomain() }).isEqualTo(listOf(tx("c1", timestamp = 9L)))
        assertThat(dao.rows.getValue("c1").awaitsChoreId).isEqualTo(null)
    }

    @Test
    fun `a held bonus from before T39 the server never recorded is sent under the chore's id`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))
        repository.addTransaction(tx("old-bonus"), awaitsApproval)
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE

        repository.syncTransactions("f1")
        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("old-bonus")) // kept until the server has it

        dataSource.addError = null
        dataSource.pushedTransactions.clear()
        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions).isEqualTo(listOf(tx("c1")))
        assertThat(dao.rows.values.map { it.toDomain() }).isEqualTo(listOf(tx("c1")))
        assertThat(dao.rows.getValue("c1").syncState).isEqualTo(SyncState.SYNCED.name)
    }

    @Test
    fun `a held bonus from before T39 whose answer was lost is not sent again`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        repository.addTransaction(tx("old-bonus"), awaitsApproval)
        dataSource.serverTransactions = listOf(tx("old-bonus"))

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("old-bonus"))
    }

    @Test
    fun `a held bonus from before T39 is dropped when the server recorded the points`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))
        repository.addTransaction(tx("old-bonus"), awaitsApproval)
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.SYNCED))
        dataSource.serverTransactions = listOf(tx("c1"))

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.keys.toList()).isEqualTo(listOf("c1"))
    }

    @Test
    fun `a held bonus is cancelled when the server kept another status`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))
        repository.addTransaction(tx("bonus"), awaitsApproval)
        // The server refused the approval; the chore pull restored its status.
        choreDao.upsertChore(choreRow(ChoreStatus.PENDING_APPROVAL, SyncState.SYNCED))

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.containsKey("bonus")).isEqualTo(false)
    }

    @Test
    fun `a held bonus is cancelled when its chore is gone`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_CREATE))
        repository.addTransaction(tx("bonus"), awaitsApproval)
        choreDao.deleteChore("c1", "f1") // the server refused the chore's create

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.size).isEqualTo(0)
        assertThat(dao.rows.containsKey("bonus")).isEqualTo(false)
    }

    @Test
    fun `a waiting bonus does not hold back other queued transactions`() = runTest {
        choreDao.upsertChore(choreRow(ChoreStatus.APPROVED, SyncState.PENDING_UPDATE))
        repository.addTransaction(tx("bonus", timestamp = 1L), awaitsApproval)
        dataSource.addError = DataError.Network.SERVICE_UNAVAILABLE
        repository.addTransaction(tx("award", timestamp = 2L))
        dataSource.addError = null
        dataSource.pushedTransactions.clear()

        repository.syncTransactions("f1")

        assertThat(dataSource.pushedTransactions.map { it.id }).isEqualTo(listOf("award"))
    }
}

internal class FakeTransactionDao : TransactionDao {
    var transactionsFlow = flowOf(emptyList<TransactionEntity>())
    val insertedTransactions = mutableListOf<TransactionEntity>()
    /** Current rows by id, as Room's REPLACE keeps them. */
    val rows = linkedMapOf<String, TransactionEntity>()

    override fun getTransactionsForUser(userId: String) = transactionsFlow
    override fun getTransactionsForFamily(familyId: String) = transactionsFlow
    override suspend fun insertTransaction(transaction: TransactionEntity) {
        insertedTransactions.add(transaction)
        rows[transaction.id] = transaction
    }
    var insertError: Exception? = null
    override suspend fun insertTransactions(transactions: List<TransactionEntity>) {
        insertError?.let { throw it }
        insertedTransactions.addAll(transactions)
        transactions.forEach { rows[it.id] = it }
    }
    override suspend fun getPendingTransactions(familyId: String): List<TransactionEntity> =
        rows.values.filter { it.familyId == familyId && it.syncState != SyncState.SYNCED.name }.sortedBy { it.timestamp }
    override suspend fun markSynced(id: String, familyId: String) {
        rows[id]?.takeIf { it.familyId == familyId }?.let { rows[id] = it.copy(syncState = SyncState.SYNCED.name) }
    }
    var parentIds = setOf("p1", "p2")
    override suspend fun deleteUnrecordedDecisions(familyId: String, pulledBy: String): Int {
        val unrecorded = rows.values.filter {
            it.familyId == familyId && it.syncState == SyncState.SYNCED.name && it.awaitsChoreId == it.id &&
                (it.userId == pulledBy || pulledBy in parentIds)
        }
        unrecorded.forEach { rows.remove(it.id) }
        return unrecorded.size
    }
    override suspend fun deleteTransaction(id: String, familyId: String) {
        if (rows[id]?.familyId == familyId) rows.remove(id)
    }
    override suspend fun clearTransactions(familyId: String) {}
}

private class FakeTransactionDataSource : TransactionDataSource(
    HttpClient(MockEngine { respondOk() })
) {
    val pushedTransactions = mutableListOf<Transaction>()
    /** Answer for [addTransaction]; [DataError.Network.SERVICE_UNAVAILABLE] simulates a down server. */
    var addError: DataError.Network? = null
    var serverTransactions = emptyList<Transaction>()
    var getError: DataError.Network? = null
    var getCalls = 0
    val sessionTokens = mutableListOf<String>()
    /** Runs during each add, e.g. to sign out while it is on its way. */
    var onAdd: suspend () -> Unit = {}
    override suspend fun getTransactions(familyId: String, userId: String?): Result<List<Transaction>, DataError.Network> {
        getCalls++
        return getError?.let { Result.Error(it) } ?: Result.Success(serverTransactions)
    }
    override suspend fun addTransaction(transaction: Transaction, sessionToken: String): Result<Unit, DataError.Network> {
        pushedTransactions.add(transaction)
        sessionTokens.add(sessionToken)
        onAdd()
        return addError?.let { Result.Error(it) } ?: Result.Success(Unit)
    }
}
