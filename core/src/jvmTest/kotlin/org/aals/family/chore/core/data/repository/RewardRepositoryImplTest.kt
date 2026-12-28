package org.aals.family.chore.core.data.repository

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.local.FamilyDatabase
import org.aals.family.chore.core.data.local.FamilyDatabaseConstructor
import org.aals.family.chore.core.data.mapper.toDto
import org.aals.family.chore.core.data.mapper.toEntity
import org.aals.family.chore.core.data.remote.RewardDataSource
import org.aals.family.chore.core.data.remote.dto.AskForRewardRequest
import org.aals.family.chore.core.data.remote.dto.CloseRewardRequest
import org.aals.family.chore.core.data.remote.dto.CreateRewardRequest
import org.aals.family.chore.core.data.remote.dto.RewardDto
import org.aals.family.chore.core.data.remote.dto.RewardRequestDto
import org.aals.family.chore.core.data.remote.dto.RewardsResponse
import org.aals.family.chore.core.data.remote.dto.UpdateRewardRequest
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.repository.RewardRequestError
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import org.aals.family.chore.core.domain.util.TimeProvider
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

/** On a real in-memory Room, as the points rules of single-device mode are DB transactions. */
class RewardRepositoryImplTest {

    private lateinit var database: FamilyDatabase
    private lateinit var repository: RewardRepositoryImpl
    private val server = FakeRewardDataSource()
    private val tokenStorage = FakeTokenStorage()
    private val time = object : TimeProvider { override fun now() = 100L }

    private val cinema = Reward("r1", "f1", "Cinema", "", 30, "bundled:cooking", 1L)
    private val request = RewardRequest("q1", "f1", "r1", "u1", "Cinema", 30, "bundled:cooking", createdAt = 100L)

    @BeforeTest
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder<FamilyDatabase>(factory = { FamilyDatabaseConstructor.initialize() })
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
        repository = RewardRepositoryImpl(database.rewardDao(), server, tokenStorage, time, Logger.withTag("Test"))
    }

    @AfterTest
    fun tearDown() = database.close()

    private suspend fun points(id: String, amount: Int, user: String = "u1") = database.transactionDao().insertTransaction(
        Transaction(id, "f1", user, "p1", amount, TransactionType.BONUS, 1L, "Dishes").toEntity()
    )

    private suspend fun ledger() = database.transactionDao().getTransactionsForFamily("f1").first().map { it.toDomain() }
    private suspend fun saved() = repository.getRewards("f1").first()
    private suspend fun requests() = repository.getRequestsForFamily("f1").first()

    private suspend fun singleDevice() {
        tokenStorage.setOfflineMode(true)
        server.error = DataError.Network.NO_INTERNET
        repository.addReward(cinema)
        points("start", 50)
    }

    // Single-device mode

    @Test
    fun `single-device mode manages rewards without the server`() = runTest {
        singleDevice()
        assertThat(repository.syncRewards("f1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.getListStatus("f1").first()).isEqualTo(ListStatus.LOADED)

        val zoo = cinema.copy(title = "Zoo", description = "On Friday", pointCost = 40, iconName = null)
        assertThat(repository.updateReward(zoo, cinema)).isEqualTo(Result.Success(Unit))
        assertThat(saved()).containsExactly(zoo)
        assertThat(repository.removeReward("f1", "r1")).isEqualTo(Result.Success(Unit))
        assertThat(saved()).isEmpty()
        assertThat(repository.updateReward(zoo, zoo)).isEqualTo(Result.Error(DataError.Local.NOT_FOUND))
        assertThat(server.calls).isEqualTo(0)
    }

    @Test
    fun `an open request reserves its points and cancelling or declining frees them`() = runTest {
        singleDevice()

        assertThat(repository.requestReward("q1", cinema, "u1")).isEqualTo(Result.Success(Unit))
        assertThat(requests()).containsExactly(request)
        assertThat(repository.requestReward("q2", cinema, "u1")).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))

        assertThat(repository.cancelRequest(request)).isEqualTo(Result.Success(Unit))
        assertThat(repository.requestReward("q2", cinema, "u1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.declineRequest(request.copy(id = "q2"), "p1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.requestReward("q3", cinema, "u1")).isEqualTo(Result.Success(Unit))

        assertThat(ledger().map { it.id }).containsExactly("start")
        assertThat(requests().associate { it.id to it.decidedBy }).isEqualTo(mapOf("q1" to "u1", "q2" to "p1", "q3" to null))
    }

    @Test
    fun `an approval writes one ledger entry and closes the request`() = runTest {
        singleDevice()
        repository.requestReward("q1", cinema, "u1")

        repeat(2) { assertThat(repository.approveRequest(request, "p1")).isEqualTo(Result.Success(Unit)) }

        assertThat(ledger().filter { it.type == TransactionType.REDEMPTION })
            .containsExactly(Transaction("q1", "f1", "u1", "p1", -30, TransactionType.REDEMPTION, 100L, "Cinema"))
        assertThat(requests().single().status).isEqualTo(RewardRequestStatus.APPROVED)
        assertThat(repository.cancelRequest(request)).isEqualTo(Result.Error(RewardRequestError.ALREADY_DECIDED))
        assertThat(repository.declineRequest(request, "p1")).isEqualTo(Result.Error(RewardRequestError.ALREADY_DECIDED))
    }

    @Test
    fun `a penalty after the request blocks the approval and changes nothing`() = runTest {
        singleDevice()
        repository.requestReward("q1", cinema, "u1")
        points("penalty", -25)

        assertThat(repository.approveRequest(request, "p1")).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))

        assertThat(requests().single().status).isEqualTo(RewardRequestStatus.OPEN)
        assertThat(ledger().sumOf { it.amount }).isEqualTo(25)
    }

    @Test
    fun `several open requests share the balance and each can be approved`() = runTest {
        singleDevice()
        val snack = cinema.copy(id = "r2", title = "Snack", pointCost = 20)
        repository.addReward(snack)
        assertThat(repository.requestReward("q1", snack, "u1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.requestReward("q2", snack, "u1")).isEqualTo(Result.Success(Unit))
        assertThat(repository.requestReward("q3", snack, "u1")).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))
        val (first, second) = requests().sortedBy { it.id }

        assertThat(repository.approveRequest(first, "p1")).isEqualTo(Result.Success(Unit))
        points("penalty", -15)
        assertThat(repository.approveRequest(second, "p1")).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))
        points("bonus", 15)
        assertThat(repository.approveRequest(second, "p1")).isEqualTo(Result.Success(Unit))

        assertThat(ledger().filter { it.type == TransactionType.REDEMPTION }.map { it.amount }).containsExactly(-20, -20)
        assertThat(ledger().sumOf { it.amount }).isEqualTo(10)
    }

    @Test
    fun `the price of the request counts after the reward was changed or removed`() = runTest {
        singleDevice()
        repository.requestReward("q1", cinema, "u1")
        val dearer = cinema.copy(pointCost = 45)
        repository.updateReward(dearer, cinema)
        assertThat(repository.requestReward("q2", cinema, "u1")).isEqualTo(Result.Error(RewardRequestError.REWARD_CHANGED))
        repository.removeReward("f1", "r1")
        assertThat(repository.requestReward("q2", dearer, "u1")).isEqualTo(Result.Error(RewardRequestError.REWARD_CHANGED))

        assertThat(repository.approveRequest(request, "p1")).isEqualTo(Result.Success(Unit))

        assertThat(ledger().sumOf { it.amount }).isEqualTo(20)
    }

    @Test
    fun `requests at the same time never reserve more than the balance`() = runTest {
        singleDevice()

        val results = (1..5).map { async(Dispatchers.IO) { repository.requestReward("q$it", cinema, "u1") } }.awaitAll()

        assertThat(results.count { it is Result.Success }).isEqualTo(1)
        assertThat(requests().size).isEqualTo(1)
    }

    // With a server

    @Test
    fun `a pull replaces the rewards and keeps requests of others on this device`() = runTest {
        database.rewardDao().upsertRewards(listOf(cinema.copy(id = "gone").toEntity(), cinema.copy(id = "other", familyId = "f2").toEntity()))
        val sibling = request.copy(id = "q2", userId = "u2")
        database.rewardDao().upsertRequests(listOf(sibling.toEntity(), request.toEntity()))
        server.rewards["r1"] = cinema.toDto()
        server.requests["q1"] = request.copy(status = RewardRequestStatus.DECLINED).toDto()

        assertThat(repository.syncRewards("f1")).isEqualTo(Result.Success(Unit))

        assertThat(saved()).containsExactly(cinema)
        assertThat(repository.getRewards("f2").first().size).isEqualTo(1)
        assertThat(repository.getRequestsForUser("f1", "u1").first().map { it.status }).containsExactly(RewardRequestStatus.DECLINED)
        assertThat(repository.getRequestsForUser("f1", "u2").first()).containsExactly(sibling)
    }

    @Test
    fun `the list counts as loaded from the first pull that worked`() = runTest {
        suspend fun status() = repository.getListStatus("f1").first()
        assertThat(status()).isEqualTo(ListStatus.NOT_LOADED)
        server.error = DataError.Network.SERVER_ERROR
        repository.syncRewards("f1")
        assertThat(status()).isEqualTo(ListStatus.FAILED)
        server.error = null
        repository.syncRewards("f1")
        server.error = DataError.Network.SERVER_ERROR
        repository.syncRewards("f1")
        assertThat(status()).isEqualTo(ListStatus.LOADED)
    }

    @Test
    fun `a failed change leaves this device as it was`() = runTest {
        repository.addReward(cinema)
        repository.requestReward("q1", cinema, "u1")
        val before = saved() to requests()
        server.error = DataError.Network.NO_INTERNET

        val offline = Result.Error(DataError.Network.NO_INTERNET)
        assertThat(repository.addReward(cinema.copy(id = "r2"))).isEqualTo(offline)
        assertThat(repository.updateReward(cinema.copy(pointCost = 1), cinema)).isEqualTo(offline)
        assertThat(repository.removeReward("f1", "r1")).isEqualTo(offline)
        val failed = Result.Error(RewardRequestError.FAILED)
        assertThat(repository.requestReward("q2", cinema, "u1")).isEqualTo(failed)
        assertThat(repository.approveRequest(request, "p1")).isEqualTo(failed)
        assertThat(repository.cancelRequest(request)).isEqualTo(failed)

        assertThat(saved() to requests()).isEqualTo(before)
        assertThat(ledger()).isEmpty()
    }

    @Test
    fun `an approval saves the entry the server wrote and queues nothing`() = runTest {
        repository.addReward(cinema)
        repository.requestReward("q1", cinema, "u1")

        assertThat(repository.approveRequest(request, "p1")).isEqualTo(Result.Success(Unit))

        assertThat(ledger()).containsExactly(Transaction("q1", "f1", "u1", "p9", -30, TransactionType.REDEMPTION, 500L, "Cinema"))
        assertThat(database.transactionDao().getPendingTransactions("f1")).isEmpty()
    }

    @Test
    fun `refusals of the server get their own reason`() = runTest {
        suspend fun ask(error: DataError.Network) = repository.also { server.error = error }.requestReward("q1", cinema, "u1")
        suspend fun approve(error: DataError.Network) = repository.also { server.error = error }.approveRequest(request, "p1")

        assertThat(ask(DataError.Network.NOT_ENOUGH_POINTS)).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))
        assertThat(ask(DataError.Network.CONFLICT)).isEqualTo(Result.Error(RewardRequestError.REWARD_CHANGED))
        assertThat(ask(DataError.Network.NOT_FOUND)).isEqualTo(Result.Error(RewardRequestError.REWARD_CHANGED))
        assertThat(approve(DataError.Network.NOT_ENOUGH_POINTS)).isEqualTo(Result.Error(RewardRequestError.NOT_ENOUGH_POINTS))
        assertThat(approve(DataError.Network.CONFLICT)).isEqualTo(Result.Error(RewardRequestError.ALREADY_DECIDED))
    }

    @Test
    fun `a create repeated with new values keeps the new values and an outdated edit is refused`() = runTest {
        val zoo = cinema.copy(title = "Zoo")
        loseAnswer { repository.addReward(cinema) }

        assertThat(repository.addReward(zoo)).isEqualTo(Result.Success(Unit))
        assertThat(saved()).containsExactly(zoo)
        assertThat(repository.updateReward(cinema.copy(pointCost = 5), cinema)).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        assertThat(saved()).containsExactly(zoo)

        server.rewards.clear() // another parent removed it
        assertThat(repository.removeReward("f1", "r1")).isEqualTo(Result.Success(Unit))
        assertThat(saved()).isEmpty()
    }

    /** The server stores what [send] sends, but this device never hears back. */
    private suspend fun loseAnswer(send: suspend () -> Result<Unit, DataError>) {
        server.losesAnswers = true
        assertThat(send()).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))
        server.losesAnswers = false
    }

    @Test
    fun `a create repeated after a lost answer does not undo another parent's edit`() = runTest {
        loseAnswer { repository.addReward(cinema) }
        val dearer = cinema.toDto().copy(pointCost = 80)
        server.rewards["r1"] = dearer

        // Also with the values of the first try, and again: only the form decides to overwrite.
        for (again in listOf(cinema, cinema.copy(pointCost = 50), cinema)) {
            assertThat(repository.addReward(again)).isEqualTo(Result.Error(DataError.Network.CONFLICT))
        }

        assertThat(server.rewards.getValue("r1")).isEqualTo(dearer)
        assertThat(saved()).isEmpty()
    }

    @Test
    fun `values of any earlier try are this parent's own and no conflict`() = runTest {
        // The first try never arrives, the answers of the next two are lost.
        server.error = DataError.Network.NO_INTERNET
        repository.addReward(cinema)
        server.error = null
        loseAnswer { repository.addReward(cinema.copy(pointCost = 40)) }
        server.losesUpdateAnswers = true
        assertThat(repository.addReward(cinema.copy(pointCost = 50))).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))
        server.losesUpdateAnswers = false
        assertThat(server.rewards.getValue("r1").pointCost).isEqualTo(50)

        val last = cinema.copy(pointCost = 60)
        assertThat(repository.addReward(last)).isEqualTo(Result.Success(Unit))

        assertThat(server.rewards.getValue("r1").pointCost).isEqualTo(60)
        assertThat(saved()).containsExactly(last)
    }
}

/** Stores what it is sent; decisions are made by `p9` at 500, as another parent's answer would be. */
private class FakeRewardDataSource : RewardDataSource(HttpClient(MockEngine { respondOk() })) {
    val rewards = linkedMapOf<String, RewardDto>()
    val requests = linkedMapOf<String, RewardRequestDto>()
    var error: DataError.Network? = null
    /** Changes are stored, but the answer never arrives. */
    var losesAnswers = false
    var losesUpdateAnswers = false
    var calls = 0

    private fun <T> answer(isLost: Boolean = losesAnswers, block: () -> Result<T, DataError.Network>): Result<T, DataError.Network> {
        calls++
        error?.let { return Result.Error(it) }
        val result = block()
        return if (isLost) Result.Error(DataError.Network.REQUEST_TIMEOUT) else result
    }

    override suspend fun getRewards(familyId: String) =
        answer { Result.Success(RewardsResponse(rewards.values.toList(), requests.values.toList())) }

    override suspend fun createReward(familyId: String, request: CreateRewardRequest) = answer {
        val v = request.values
        Result.Success(rewards.getOrPut(request.id) { RewardDto(request.id, familyId, v.title, v.description, v.pointCost, v.iconName, 1L) })
    }

    override suspend fun updateReward(familyId: String, rewardId: String, request: UpdateRewardRequest) = answer(isLost = losesAnswers || losesUpdateAnswers) {
        val old = rewards[rewardId] ?: return@answer Result.Error(DataError.Network.NOT_FOUND)
        val seen = request.seen
        if (old.title != seen.title || old.pointCost != seen.pointCost) return@answer Result.Error(DataError.Network.CONFLICT)
        val v = request.values
        Result.Success(old.copy(title = v.title, description = v.description, pointCost = v.pointCost, iconName = v.iconName).also { rewards[rewardId] = it })
    }

    override suspend fun removeReward(familyId: String, rewardId: String) =
        answer { if (rewards.remove(rewardId) == null) Result.Error(DataError.Network.NOT_FOUND) else Result.Success(Unit) }

    override suspend fun askForReward(familyId: String, request: AskForRewardRequest) = answer {
        val reward = rewards.getValue(request.rewardId)
        Result.Success(
            requests.getOrPut(request.id) {
                RewardRequestDto(
                    request.id, familyId, reward.id, "u1", reward.title, reward.pointCost, reward.iconName, RewardRequestStatus.OPEN, 100L
                )
            }
        )
    }

    override suspend fun closeRequest(familyId: String, requestId: String, request: CloseRewardRequest) = answer {
        Result.Success(requests.getValue(requestId).copy(status = request.status, decidedBy = "p9", decidedAt = 500L).also { requests[requestId] = it })
    }
}
