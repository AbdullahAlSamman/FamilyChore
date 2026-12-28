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

    @Test
    fun `only open requests reserve points`() {
        val requests = RewardRequestStatus.entries.map { request.copy(id = it.name, status = it) } + request.copy(pointCost = 5)

        assertThat(availablePoints(50, requests)).isEqualTo(15)
        assertThat(availablePoints(10, listOf(request))).isEqualTo(-20)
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
