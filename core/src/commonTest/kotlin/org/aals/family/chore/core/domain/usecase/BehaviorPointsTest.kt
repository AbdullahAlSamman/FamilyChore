package org.aals.family.chore.core.domain.usecase

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.BehaviorItem
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.validation.BehaviorValidator
import org.aals.family.chore.core.domain.validation.IdValidator
import kotlin.test.Test

class BehaviorPointsTest {

    private val lying = BehaviorItem("b1", "f1", "Lying", -5, 1L)
    private val deduction = behaviorTransaction(lying, "u1", "p1", "  About homework ", 10L)

    @Test
    fun `an entry copies everything about the behavior`() {
        assertThat(deduction).isEqualTo(
            Transaction(
                deduction.id, "f1", "u1", "p1", -5, TransactionType.PENALTY, 10L, "Lying",
                behaviorId = "b1", comment = "About homework"
            )
        )
        assertThat(behaviorTransaction(lying.copy(points = 5), "u1", "p1", " ", 10L).type).isEqualTo(TransactionType.BONUS)
        assertThat(behaviorTransaction(lying, "u1", "p1", " ", 10L).comment).isNull()
    }

    @Test
    fun `giving back is the opposite entry with an id made from the deduction`() {
        val giveBack = giveBackTransaction(deduction, "p2", null, 20L)

        assertThat(giveBack).isNotNull()
        assertThat(giveBack!!.amount).isEqualTo(5)
        assertThat(giveBack.adminId).isEqualTo("p2")
        assertThat(giveBack.comment).isNull()
        assertThat(giveBack.id).isEqualTo(giveBackTransaction(deduction, "p1", "Again", 30L)?.id)
        assertThat(IdValidator.validate(giveBack.id)).isNull()
        assertThat(giveBack.givesBack(deduction)).isTrue()
        assertThat(BehaviorValidator.validateEntry(giveBack)).isEqualTo(emptyMap())
    }

    @Test
    fun `only behavior deductions can be given back`() {
        val giveBack = giveBackTransaction(deduction, "p1", null, 20L)!!
        assertThat(giveBackTransaction(giveBack, "p1", null, 30L)).isNull()
        assertThat(giveBackTransaction(deduction.copy(behaviorId = null), "p1", null, 30L)).isNull()
        assertThat(giveBackTransaction(deduction.copy(amount = 5), "p1", null, 30L)).isNull()
        assertThat(giveBack.copy(amount = 6).givesBack(deduction)).isFalse()
        assertThat(giveBack.copy(userId = "u2").givesBack(deduction)).isFalse()
    }

    @Test
    fun `entries from before behavior ids are known by the default names`() {
        val old = deduction.copy(behaviorId = null, note = BehaviorDefaults.RUDENESS)
        assertThat(old.isBehaviorEntry).isTrue()
        assertThat(old.copy(note = "Dishes").isBehaviorEntry).isFalse()
        assertThat(deduction.isBehaviorEntry).isTrue()
    }

    @Test
    fun `an old deduction can be given back too but an old chore penalty cannot`() {
        val old = deduction.copy(behaviorId = null, note = BehaviorDefaults.RUDENESS)
        val giveBack = giveBackTransaction(old, "p1", null, 20L)!!

        assertThat(giveBack.givesBack(old)).isTrue()
        assertThat(giveBack.isBehaviorEntry).isTrue()
        assertThat(BehaviorValidator.validateEntry(giveBack)).isEqualTo(emptyMap())
        assertThat(giveBackTransaction(old.copy(note = "Dishes"), "p1", null, 20L)).isNull()
    }

    @Test
    fun `the defaults are valid - in order and have new ids each time`() {
        val first = BehaviorDefaults.create("f1", 100L)
        val second = BehaviorDefaults.create("f1", 100L)
        assertThat((first + second).map { it.id }.toSet().size).isEqualTo(8)
        assertThat(first.map { it.name }).isEqualTo(BehaviorDefaults.names.toList())
        assertThat(first.map { it.createdAt }).isEqualTo(listOf(100L, 101L, 102L, 103L))
        first.forEach {
            assertThat(BehaviorValidator.validateName(it.name)).isNull()
            assertThat(BehaviorValidator.validateSignedPoints(it.points)).isNull()
        }
    }
}
