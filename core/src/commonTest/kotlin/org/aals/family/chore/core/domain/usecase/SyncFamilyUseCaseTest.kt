package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.ListStatus
import org.aals.family.chore.core.domain.model.ChoreStatusConfirmation
import org.aals.family.chore.core.domain.model.Family
import org.aals.family.chore.core.domain.model.RefusedChange
import org.aals.family.chore.core.domain.model.Reward
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.User
import org.aals.family.chore.core.domain.model.UserRole
import org.aals.family.chore.core.domain.repository.AuthRepository
import org.aals.family.chore.core.domain.repository.BehaviorRepository
import org.aals.family.chore.core.domain.repository.ChoreRepository
import org.aals.family.chore.core.domain.repository.RewardRepository
import org.aals.family.chore.core.domain.repository.TransactionRepository
import org.aals.family.chore.core.domain.util.DataError
import org.aals.family.chore.core.domain.util.Result
import kotlin.test.BeforeTest
import kotlin.test.Test

class SyncFamilyUseCaseTest {

    /** What was synced, in order. */
    private val calls = mutableListOf<String>()
    private val errors = mutableMapOf<String, DataError.Network>()
    private var onChores: suspend () -> Unit = {}
    private val tokens = FakeTokenStorage()
    private lateinit var sync: SyncFamilyUseCase

    @BeforeTest
    fun setUp() {
        tokens.signIn("parent1")
        sync = SyncFamilyUseCase(
            choreRepository = object : ChoreRepository by RecordingChoreRepository(emptyList()) {
                override suspend fun syncChores(familyId: String): Result<Unit, DataError> {
                    onChores()
                    return answer("chores")
                }
            },
            transactionRepository = StubTransactions { answer("points") },
            behaviorRepository = StubBehaviors { answer("behaviors") },
            rewardRepository = StubRewards { answer("rewards") },
            authRepository = StubMembers {
                when (val result = answer("members")) {
                    is Result.Error -> result
                    is Result.Success -> Result.Success(
                        listOf(User("parent1", it, "Mama", UserRole.PARENT), User("child1", it, "Sara", UserRole.CHILD))
                    )
                }
            },
            tokenStorage = tokens,
            logger = Logger.withTag("SyncFamilyUseCaseTest"),
        )
    }

    private fun answer(name: String): Result<Unit, DataError.Network> {
        calls += name
        return errors[name]?.let { Result.Error(it) } ?: Result.Success(Unit)
    }

    @Test
    fun `a parent syncs chores before points - then members - behaviors and rewards`() = runTest {
        assertThat(sync("family1")).isEqualTo(Result.Success(Unit))

        assertThat(calls).containsExactly("chores", "points", "members", "behaviors", "rewards")
    }

    @Test
    fun `a child does not ask for the behavior list`() = runTest {
        tokens.signIn("child1")

        sync("family1")

        assertThat(calls).containsExactly("chores", "points", "members", "rewards")
    }

    @Test
    fun `nothing is sent in single device mode or with no one signed in`() = runTest {
        tokens.setOfflineMode(true)
        assertThat(sync("family1")).isEqualTo(Result.Success(Unit))

        tokens.setOfflineMode(false)
        tokens.clearAuth()
        assertThat(sync("family1")).isEqualTo(Result.Success(Unit))

        assertThat(calls).isEmpty()
    }

    @Test
    fun `an unreachable server ends the sync at once`() = runTest {
        errors["chores"] = DataError.Network.REQUEST_TIMEOUT

        assertThat(sync("family1")).isEqualTo(Result.Error(DataError.Network.REQUEST_TIMEOUT))

        assertThat(calls).containsExactly("chores")
    }

    @Test
    fun `any other error is returned after the rest was synced`() = runTest {
        errors["chores"] = DataError.Network.SERVER_ERROR
        errors["points"] = DataError.Network.FORBIDDEN

        assertThat(sync("family1")).isEqualTo(Result.Error(DataError.Network.SERVER_ERROR))

        assertThat(calls).containsExactly("chores", "points", "members", "behaviors", "rewards")
    }

    @Test
    fun `a step that throws is an error and does not stop the others`() = runTest {
        onChores = { throw IllegalStateException("database closed") }

        assertThat(sync("family1")).isEqualTo(Result.Error(DataError.Local.UNKNOWN))

        assertThat(calls).containsExactly("points", "members", "behaviors", "rewards")
    }

    @Test
    fun `calls during a sync share one further run`() = runTest {
        val gate = CompletableDeferred<Unit>()
        onChores = { gate.await() }
        val first = async { sync("family1") }
        runCurrent()
        val later = List(3) { async { sync("family1") } }
        runCurrent()

        gate.complete(Unit)

        (later + first).forEach { assertThat(it.await()).isEqualTo(Result.Success(Unit)) }
        assertThat(calls.count { it == "chores" }).isEqualTo(2)
    }

    @Test
    fun `a call waiting behind a cancelled sync still syncs`() = runTest {
        val gate = CompletableDeferred<Unit>()
        onChores = { gate.await() }
        val first = launch { sync("family1") }
        runCurrent()
        val second = async { sync("family1") }
        runCurrent()

        first.cancelAndJoin()
        gate.complete(Unit)

        assertThat(second.await()).isEqualTo(Result.Success(Unit))
        assertThat(calls).containsExactly("chores", "points", "members", "behaviors", "rewards")
    }

    @Test
    fun `a waiting call for another family runs for that family`() = runTest {
        val gate = CompletableDeferred<Unit>()
        onChores = { gate.await() }
        val runs = listOf("family1", "family1", "family2").map { family -> async { sync(family) }.also { runCurrent() } }

        gate.complete(Unit)
        runs.forEach { it.await() }

        assertThat(calls.count { it == "chores" }).isEqualTo(3)
    }
}

private class StubTransactions(private val onSync: () -> Result<Unit, DataError>) : TransactionRepository {
    override fun getTransactionsForUser(userId: String): Flow<List<Transaction>> = emptyFlow()
    override fun getTransactionsForFamily(familyId: String): Flow<List<Transaction>> = emptyFlow()
    override suspend fun syncTransactions(familyId: String): Result<Unit, DataError> = onSync()
    override suspend fun addTransaction(transaction: Transaction, awaits: ChoreStatusConfirmation?) = unused()
    override val refusedChanges: Flow<RefusedChange> = emptyFlow()
}

private class StubBehaviors(private val onSync: () -> Result<Unit, DataError>) : BehaviorRepository {
    override fun getBehaviors(familyId: String): Flow<List<BehaviorItem>> = emptyFlow()
    override fun getListStatus(familyId: String): Flow<ListStatus> = emptyFlow()
    override suspend fun syncBehaviors(familyId: String): Result<Unit, DataError> = onSync()
    override suspend fun addBehavior(item: BehaviorItem) = unused()
    override suspend fun updateBehavior(item: BehaviorItem, seen: BehaviorItem) = unused()
    override suspend fun removeBehavior(familyId: String, behaviorId: String) = unused()
}

private class StubRewards(private val onSync: () -> Result<Unit, DataError>) : RewardRepository {
    override fun getRewards(familyId: String): Flow<List<Reward>> = emptyFlow()
    override fun getRequestsForFamily(familyId: String): Flow<List<RewardRequest>> = emptyFlow()
    override fun getRequestsForUser(familyId: String, userId: String): Flow<List<RewardRequest>> = emptyFlow()
    override fun getListStatus(familyId: String): Flow<ListStatus> = emptyFlow()
    override suspend fun syncRewards(familyId: String): Result<Unit, DataError> = onSync()
    override suspend fun addReward(reward: Reward) = unused()
    override suspend fun updateReward(reward: Reward, seen: Reward) = unused()
    override suspend fun removeReward(familyId: String, rewardId: String) = unused()
    override suspend fun requestReward(requestId: String, reward: Reward, userId: String) = Result.Success(Unit)
    override suspend fun cancelRequest(request: RewardRequest) = Result.Success(Unit)
    override suspend fun approveRequest(request: RewardRequest, parentId: String) = Result.Success(Unit)
    override suspend fun declineRequest(request: RewardRequest, parentId: String) = Result.Success(Unit)
}

private class StubMembers(private val onPull: (String) -> Result<List<User>, DataError.Network>) : AuthRepository {
    override suspend fun getFamilyMembers(familyId: String): Result<List<User>, DataError.Network> = onPull(familyId)
    override fun observeFamilyMembers(familyId: String): Flow<List<User>> = emptyFlow()
    override suspend fun getSavedFamilyMembers(familyId: String): List<User> = emptyList()
    override suspend fun createFamily(familyName: String, parentNickname: String, pin: String) = unused()
    override suspend fun getFamilies(): Result<List<Family>, DataError.Network> = unused()
    override suspend fun generatePairingToken(familyId: String) = unused()
    override suspend fun getInviteStatus(familyId: String, pairingToken: String) = unused()
    override suspend fun getPairingUsers(pairingToken: String) = unused()
    override suspend fun confirmPairing(pairingToken: String, userId: String) = unused()
    override suspend fun setupPin(userId: String, pin: String) = unused()
    override suspend fun verifyPin(userId: String, pin: String) = unused()
    override suspend fun addFamilyMember(familyId: String, nickname: String, role: UserRole, pin: String?, requiresPin: Boolean) = unused()
    override suspend fun updateUserPinRequirement(userId: String, requiresPin: Boolean) = unused()
    override suspend fun getUser(userId: String) = unused()
    override suspend fun selectUser(userId: String) = unused()
    override suspend fun signOut() = Unit
    override suspend fun renewSession() = org.aals.family.chore.core.domain.model.SessionRenewal.NotNeeded
    override suspend fun leaveFamily() = Unit
    override suspend fun getCurrentUser() = unused()
}

private fun unused(): Result.Error<DataError.Network> = Result.Error(DataError.Network.UNKNOWN)
