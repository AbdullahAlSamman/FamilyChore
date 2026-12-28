package org.aals.family.chore.core.data.local

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.SavedSignIns
import org.aals.family.chore.core.domain.util.SlowPinHash
import org.aals.family.chore.core.domain.util.toSha256
import org.aals.family.chore.core.data.local.entity.BehaviorEntity
import org.aals.family.chore.core.data.local.entity.ChoreEntity
import org.aals.family.chore.core.data.local.entity.FamilyEntity
import org.aals.family.chore.core.data.local.entity.TransactionEntity
import org.aals.family.chore.core.data.local.entity.UserEntity
import org.aals.family.chore.core.domain.model.TransactionType
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

class FamilyDatabaseTest {

    private lateinit var dbFile: File
    private lateinit var database: FamilyDatabase

    @BeforeTest
    fun setup() {
        dbFile = File.createTempFile("test_family_db_", ".db")
        database = Room.databaseBuilder<FamilyDatabase>(
            name = dbFile.absolutePath,
            factory = { FamilyDatabaseConstructor.initialize() }
        )
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    @AfterTest
    fun tearDown() {
        database.close()
        dbFile.delete()
    }

    @Test
    fun `test FamilyDao insert and query`() = runTest {
        val familyDao = database.familyDao()
        val family = FamilyEntity(id = "f1", name = "The Smiths")
        familyDao.upsertFamily(family)

        val retrieved = familyDao.getFamilyById("f1")
        assertThat(retrieved).isNotNull()
        assertThat(retrieved?.name).isEqualTo("The Smiths")
    }

    @Test
    fun `test UserDao insert and query`() = runTest {
        val userDao = database.userDao()
        val user = UserEntity(
            id = "u1",
            familyId = "f1",
            name = "John",
            role = "PARENT",
            pin = "1234",
            requiresPin = true
        )
        userDao.upsertUser(user)

        val retrieved = userDao.getUserById("u1")
        assertThat(retrieved).isNotNull()
        assertThat(retrieved?.name).isEqualTo("John")
    }

    @Test
    fun `server copies of members keep the PIN and picture columns of this device`() = runTest {
        val dao = database.userDao()
        val server = UserEntity("a", "f1", "New", "CHILD", null, true, "server.png")
        dao.upsertUser(server.copy(name = "Old", profilePicture = "/local.png"))
        dao.updatePin("a", "f1", "pbkdf2\$1\$aa\$bb")

        dao.replaceFamilyUsers("f1", listOf(server))
        assertThat(dao.getUserById("a")).isEqualTo(server.copy(pin = "pbkdf2\$1\$aa\$bb", profilePicture = "/local.png"))
    }

    @Test
    fun `clearing the saved sign-ins keeps other families and the PINs of single-device mode`() = runTest {
        val dao = database.userDao()
        val slowHash = SlowPinHash.create("1234".toSha256(), iterations = 1)
        fun member(id: String, familyId: String, pin: String?) = UserEntity(id, familyId, id, "PARENT", pin, true)
        listOf(
            member("slow", "f1", slowHash),
            member("noPin", "f1", SavedSignIns.NO_PIN),
            member("singleDevice", "f1", "1234".toSha256()),
            member("other", "f2", slowHash),
        ).forEach { dao.upsertUser(it) }

        dao.clearPins("f1")

        assertThat(dao.getUserById("slow")?.pin).isEqualTo(null)
        assertThat(dao.getUserById("noPin")?.pin).isEqualTo(null)
        assertThat(dao.getUserById("singleDevice")?.pin).isEqualTo("1234".toSha256())
        assertThat(dao.getUserById("other")?.pin).isEqualTo(slowHash)
    }

    @Test
    fun `replacing the members is seen as one change`() = runTest {
        fun member(id: String) = UserEntity(id, "f1", id, "CHILD", null, false)
        val dao = database.userDao()
        dao.replaceFamilyUsers("f1", listOf(member("a"), member("b")))

        dao.getUsers("f1").test {
            assertThat(awaitItem().map { it.id }).isEqualTo(listOf("a", "b"))
            dao.replaceFamilyUsers("f1", listOf(member("b"), member("c")))
            assertThat(awaitItem().map { it.id }).isEqualTo(listOf("b", "c"))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `test ChoreDao insert and query`() = runTest {
        val choreDao = database.choreDao()
        val chore = ChoreEntity(
            id = "c1",
            familyId = "f1",
            name = "Wash Dishes",
            description = "Clean all dirty dishes",
            points = 10,
            status = "PENDING",
            assignedTo = "u1",
            createdBy = "u2",
            createdAt = 1000L,
            updatedAt = 1000L
        )
        choreDao.upsertChore(chore)

        val retrieved = choreDao.getChoreById("c1", "f1")
        assertThat(retrieved).isNotNull()
        assertThat(retrieved?.name).isEqualTo("Wash Dishes")
    }

    @Test
    fun `test TransactionDao insert and query with TransactionTypeConverters`() = runTest {
        val transactionDao = database.transactionDao()
        val transaction = TransactionEntity(
            id = "t1",
            familyId = "f1",
            userId = "u1",
            adminId = null,
            amount = 50,
            type = TransactionType.BONUS,
            timestamp = 2000L,
            note = "Bought toy"
        )
        transactionDao.insertTransaction(transaction)

        transactionDao.getTransactionsForUser("u1").test {
            val list = awaitItem()
            assertThat(list.size).isEqualTo(1)
            assertThat(list[0].type).isEqualTo(TransactionType.BONUS)
            assertThat(list[0].amount).isEqualTo(50)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an unsent picture is listed until it is sent or replaced`() = runTest {
        val dao = database.choreDao()
        val chore = ChoreEntity(
            id = "c1", familyId = "f1", name = "Dishes", description = null, points = 1, status = "PENDING",
            assignedTo = "u1", createdBy = "p1", createdAt = 1L, updatedAt = 1L
        )
        dao.upsertChore(chore)
        dao.upsertChore(chore.copy(id = "new", syncState = "PENDING_CREATE", iconName = "/n.jpg", unsentPicture = "/n.jpg"))
        assertThat(dao.getChoresWithUnsentPicture("f1").size).isEqualTo(0)

        dao.updateOwnPicture("c1", "f1", "/a.jpg", "/a.jpg")
        assertThat(dao.getChoresWithUnsentPicture("f1").map { it.id }).isEqualTo(listOf("c1"))

        dao.updateChoreIcon("c1", "f1", "bundled:clean")
        assertThat(dao.getChoresWithUnsentPicture("f1").size).isEqualTo(0)

        dao.updateOwnPicture("c1", "f1", "/b.jpg", "/b.jpg")
        dao.clearUnsentPicture("c1", "f1")
        assertThat(dao.getChoresWithUnsentPicture("f1").size).isEqualTo(0)
    }

    @Test
    fun `behaviors are listed oldest first without removed ones`() = runTest {
        val dao = database.behaviorDao()
        fun row(id: String, createdAt: Long, family: String = "f1") = BehaviorEntity(id, family, "Name $id", 5, createdAt)
        dao.upsertBehaviors(listOf(row("late", 2L), row("early", 1L), row("other", 1L, family = "f2")))
        assertThat(dao.getBehaviors("f1").first().map { it.id }).isEqualTo(listOf("early", "late"))

        assertThat(dao.updateBehavior("early", "f1", "Kind", -7)).isEqualTo(1)
        assertThat(dao.updateBehavior("other", "f1", "Kind", -7)).isEqualTo(0)
        dao.removeBehavior("late", "f1")
        assertThat(dao.getBehaviors("f1").first()).isEqualTo(listOf(row("early", 1L).copy(name = "Kind", points = -7)))

        dao.replaceFamilyBehaviors("f1", listOf(row("new", 3L)))
        assertThat(dao.getBehaviors("f1").first().map { it.id }).isEqualTo(listOf("new"))
        assertThat(dao.getBehaviors("f2").first().size).isEqualTo(1)
    }

    @Test
    fun `only confirmed local copies of decisions count as unrecorded`() = runTest {
        val dao = database.transactionDao()
        fun row(id: String, syncState: String, awaits: String?, family: String = "f1") = TransactionEntity(
            id = id, familyId = family, userId = "u1", adminId = "p1", amount = 1, type = TransactionType.BONUS,
            timestamp = 1L, note = null, syncState = syncState, awaitsChoreId = awaits
        )
        dao.insertTransactions(
            listOf(
                row("copy", "SYNCED", awaits = "copy"),
                row("queued", "PENDING_CREATE", awaits = "queued"),
                row("server", "SYNCED", awaits = null),
                row("other", "SYNCED", awaits = "other", family = "f2"),
            )
        )

        database.userDao().upsertUser(UserEntity("p1", "f1", "Mama", "PARENT", pin = null, requiresPin = true))
        database.userDao().upsertUser(UserEntity("u2", "f1", "Sami", "CHILD", pin = null, requiresPin = false))

        assertThat(dao.deleteUnrecordedDecisions("f1", pulledBy = "u2")).isEqualTo(0) // u1's entry is not in u2's pull
        assertThat(dao.deleteUnrecordedDecisions("f1", pulledBy = "p1")).isEqualTo(1)
        dao.insertTransaction(row("copy", "SYNCED", awaits = "copy"))
        assertThat(dao.deleteUnrecordedDecisions("f1", pulledBy = "u1")).isEqualTo(1)

        dao.getTransactionsForUser("u1").test {
            assertThat(awaitItem().map { it.id }.toSet()).isEqualTo(setOf("queued", "server", "other"))
            cancelAndIgnoreRemainingEvents()
        }
    }
}
