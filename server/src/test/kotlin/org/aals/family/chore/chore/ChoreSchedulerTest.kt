package org.aals.family.chore.chore

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import org.aals.family.chore.auth.TestFamilies
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.core.domain.model.Chore
import org.aals.family.chore.core.domain.model.ChoreStatus
import org.aals.family.chore.core.domain.model.Recurrence
import org.aals.family.chore.core.domain.model.SYSTEM_ACTOR_ID
import org.aals.family.chore.data.local.ChoreAuditTable
import org.aals.family.chore.data.local.ChoreProofsTable
import org.aals.family.chore.data.local.ChoresTable
import org.aals.family.chore.data.local.TransactionsTable
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.domain.repository.ChoreRepository
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** T40: the server keeps recurring chores up to date for every family, as the shared planner says. */
class ChoreSchedulerTest {

    private val testDir = File("data_test_chore_scheduler")
    private val fixture = TestFamilies()
    private val chores = SqlChoreRepository()

    private val utc = TimeZone.UTC
    private val now = LocalDateTime(2026, 12, 16, 10, 0, 0).toInstant(utc).toEpochMilliseconds()
    private val today = LocalDateTime(2026, 12, 16, 0, 0, 0).toInstant(utc).toEpochMilliseconds()
    private val yesterday = LocalDateTime(2026, 12, 15, 0, 0, 0).toInstant(utc).toEpochMilliseconds()

    private val scheduler = ChoreScheduler(chores, fixture.families, ChoreSessionManager(), clock = { now }, timeZone = utc)

    @BeforeTest
    fun setUp() {
        testDir.deleteRecursively()
        testDir.mkdirs()
        Database.connect(url = "jdbc:sqlite:${testDir.path}/test.db", driver = "org.sqlite.JDBC")
        transaction { SchemaUtils.create(*TestFamilies.TABLES, ChoresTable, ChoreProofsTable, ChoreAuditTable, TransactionsTable) }
        fixture.insert()
    }

    @AfterTest
    fun tearDown() {
        testDir.deleteRecursively()
    }

    private fun chore(
        id: String,
        familyId: String = "f1",
        assignedTo: String = "u1",
        createdBy: String = "p1",
        recurrence: Recurrence = Recurrence.NONE,
        parentChoreId: String? = null,
        dueDate: Long? = null,
        status: ChoreStatus = ChoreStatus.PENDING,
    ) = Chore(
        id = id, familyId = familyId, name = "Dishes", description = null, points = 5, status = status,
        assignedTo = assignedTo, createdBy = createdBy, createdAt = 1L, updatedAt = 1L,
        recurrence = recurrence, parentChoreId = parentChoreId, dueDate = dueDate
    )

    private fun familyChores(familyId: String) = runBlocking { chores.getChoresByFamily(familyId) }

    @Test
    fun `creates today's and tomorrow's instances once`() = runBlocking {
        chores.createChore(chore("t1", recurrence = Recurrence.DAILY), "p1")

        scheduler.runOnce()
        scheduler.runOnce()

        val instances = familyChores("f1").filter { it.parentChoreId == "t1" }
        assertEquals(setOf("t1_2026-12-16", "t1_2026-12-17"), instances.map { it.id }.toSet())
        assertTrue(instances.all { it.status == ChoreStatus.PENDING && it.createdBy == "p1" && it.assignedTo == "u1" })
    }

    @Test
    fun `a new server time zone does not repeat today's instances`() = runBlocking {
        chores.createChore(chore("t1", recurrence = Recurrence.DAILY), "p1")
        scheduler.runOnce()

        // 10:00 UTC is the same calendar day in both zones.
        listOf("America/New_York", "Asia/Tokyo").forEach { zone ->
            ChoreScheduler(chores, fixture.families, ChoreSessionManager(), clock = { now }, timeZone = TimeZone.of(zone)).runOnce()
        }

        val instances = familyChores("f1").filter { it.parentChoreId == "t1" }
        assertEquals(setOf("t1_2026-12-16", "t1_2026-12-17"), instances.map { it.id }.toSet())
        assertTrue(instances.all { it.status == ChoreStatus.PENDING })
    }

    @Test
    fun `rejects missed open instances and leaves work waiting for review`() = runBlocking {
        chores.createChore(chore("missed", parentChoreId = "t1", dueDate = yesterday), "p1")
        chores.createChore(chore("started", parentChoreId = "t1", dueDate = yesterday, status = ChoreStatus.IN_PROGRESS), "p1")
        chores.createChore(chore("waiting", parentChoreId = "t1", dueDate = yesterday, status = ChoreStatus.PENDING_APPROVAL), "p1")
        chores.createChore(chore("today", parentChoreId = "t1", dueDate = today), "p1")

        scheduler.runOnce()

        val statuses = familyChores("f1").associate { it.id to it.status }
        assertEquals(ChoreStatus.REJECTED, statuses["missed"])
        assertEquals(ChoreStatus.REJECTED, statuses["started"])
        assertEquals(ChoreStatus.PENDING_APPROVAL, statuses["waiting"])
        assertEquals(ChoreStatus.PENDING, statuses["today"])
    }

    @Test
    fun `runs at the same time create each instance once`() = runBlocking {
        chores.createChore(chore("t1", recurrence = Recurrence.DAILY), "p1")

        launch(Dispatchers.IO) { repeat(5) { launch { scheduler.runForFamily("f1") } } }.join()

        assertEquals(2, familyChores("f1").count { it.parentChoreId == "t1" })
    }

    @Test
    fun `a family whose upkeep fails does not stop the others`() = runBlocking {
        chores.createChore(chore("t2", familyId = "f2", assignedTo = "v1", createdBy = "p2", recurrence = Recurrence.DAILY), "p1")
        val failingForF1 = object : ChoreRepository by chores {
            override suspend fun getChoresByFamily(familyId: String): List<Chore> =
                if (familyId == "f1") error("broken row") else chores.getChoresByFamily(familyId)
        }

        ChoreScheduler(failingForF1, fixture.families, ChoreSessionManager(), clock = { now }, timeZone = utc).runOnce()

        assertEquals(2, familyChores("f2").count { it.parentChoreId == "t2" })
    }

    @Test
    fun `every family is kept up in its own family`() = runBlocking {
        chores.createChore(chore("t1", recurrence = Recurrence.DAILY), "p1")
        chores.createChore(chore("t2", familyId = "f2", assignedTo = "v1", createdBy = "p2", recurrence = Recurrence.DAILY), "p1")

        scheduler.runOnce()

        assertEquals(setOf("t1_2026-12-16", "t1_2026-12-17"), familyChores("f1").filter { it.parentChoreId != null }.map { it.id }.toSet())
        assertEquals(setOf("t2_2026-12-16", "t2_2026-12-17"), familyChores("f2").filter { it.parentChoreId != null }.map { it.id }.toSet())
    }

    @Test
    fun `a missed chore costs no points and the system is audited as the actor`() = runBlocking {
        chores.createChore(chore("t1", recurrence = Recurrence.DAILY), "p1")
        chores.createChore(chore("missed", parentChoreId = "t1", dueDate = yesterday).copy(penalty = 5), "p1")

        scheduler.runOnce()

        assertEquals(emptyList(), SqlTransactionRepository().getTransactionsForFamily("f1"))
        val bySystem = transaction {
            ChoreAuditTable.selectAll().map { it }
                .filter { it[ChoreAuditTable.actorId] == SYSTEM_ACTOR_ID }
                .map { it[ChoreAuditTable.choreId] to it[ChoreAuditTable.action] }
        }
        assertEquals(
            setOf("missed" to "STATUS_CHANGED", "t1_2026-12-16" to "CREATED", "t1_2026-12-17" to "CREATED"),
            bySystem.toSet()
        )
    }
}
