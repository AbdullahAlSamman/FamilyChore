package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import org.aals.family.chore.core.domain.model.RewardRequest
import org.aals.family.chore.core.domain.model.RewardRequestStatus
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import kotlin.test.Test

class RewardPointsTest {

    private val request = RewardRequest("q1", "f1", "r1", "u1", "Cinema", 30, createdAt = 1L)

    @Test
    fun `the ledger entry takes the price of the request under its id`() {
        assertThat(redemptionTransaction(request, "p1", 7L))
            .isEqualTo(Transaction("q1", "f1", "u1", "p1", -30, TransactionType.REDEMPTION, 7L, "Cinema"))
    }

    private fun bonus(amount: Int, id: String = "b1") = Transaction(id, "f1", "u1", "p1", amount, TransactionType.BONUS, 1L, "Dishes")

    @Test
    fun `open requests reserve points and declined or cancelled ones do not`() {
        val closed = listOf(RewardRequestStatus.DECLINED, RewardRequestStatus.CANCELLED).map { request.copy(id = it.name, status = it) }

        assertThat(availablePoints(listOf(bonus(50)), closed + request + request.copy(id = "q2", pointCost = 5))).isEqualTo(15)
        assertThat(availablePoints(listOf(bonus(10)), listOf(request))).isEqualTo(-20)
    }

    @Test
    fun `an approved price counts once whether the request or its entry arrives first`() {
        val approved = request.copy(status = RewardRequestStatus.APPROVED)
        val before = listOf(bonus(50))
        val after = before + redemptionTransaction(request, "p1", 7L)

        assertThat(availablePoints(before, listOf(request))).isEqualTo(20)
        assertThat(availablePoints(before, listOf(approved))).isEqualTo(20)
        assertThat(availablePoints(after, listOf(request))).isEqualTo(20)
        assertThat(availablePoints(after, listOf(approved))).isEqualTo(20)
    }

    @Test
    fun `old approvals do not count while the ledger is not loaded`() {
        assertThat(availablePoints(emptyList(), listOf(request.copy(status = RewardRequestStatus.APPROVED)))).isEqualTo(0)
    }

    @Test
    fun `only a redemption settles a request`() {
        assertThat(availablePoints(listOf(bonus(50, id = "q1")), listOf(request))).isEqualTo(20)
    }

    @Test
    fun `a reward named like a default behavior is no behavior entry and cannot be given back`() {
        val entry = redemptionTransaction(request.copy(rewardTitle = "Politeness"), "p1", 7L)

        assertThat(entry.isBehaviorEntry).isFalse()
        assertThat(giveBackTransaction(entry, "p1", null, 8L)).isNull()
    }

    @Test
    fun `a redemption is no valid entry for the ledger route`() {
        assertThat(BehaviorValidator.validateEntry(redemptionTransaction(request, "p1", 7L)).keys).contains("type")
    }
}
