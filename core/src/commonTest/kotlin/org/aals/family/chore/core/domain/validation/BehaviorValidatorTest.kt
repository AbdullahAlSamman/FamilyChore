package org.aals.family.chore.core.domain.validation

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.aals.family.chore.core.domain.model.Transaction
import org.aals.family.chore.core.domain.model.TransactionType
import org.aals.family.chore.core.domain.validation.BehaviorValidationError.CommentError
import org.aals.family.chore.core.domain.validation.BehaviorValidationError.EntryError
import org.aals.family.chore.core.domain.validation.BehaviorValidationError.NameError
import org.aals.family.chore.core.domain.validation.BehaviorValidationError.PointsError
import kotlin.test.Test

class BehaviorValidatorTest {

    @Test
    fun `a name has 3 to 80 letters or spaces of any language`() {
        listOf("Rude", "كذب", "Helping others", "a".repeat(80), " Lies ").forEach {
            assertThat(BehaviorValidator.validateName(it)).isNull()
        }
        listOf("كذّب", "تَعَاوُن", "मदद करना").forEach { assertThat(BehaviorValidator.validateName(it)).isNull() }
        assertThat(BehaviorValidator.validateName("\u0651\u064E\u0651")).isEqualTo(NameError.INVALID_CHARACTERS)
        assertThat(BehaviorValidator.validateName("  ")).isEqualTo(NameError.EMPTY)
        assertThat(BehaviorValidator.validateName("ab ")).isEqualTo(NameError.TOO_SHORT)
        assertThat(BehaviorValidator.validateName("a".repeat(81))).isEqualTo(NameError.TOO_LONG)
        assertThat(BehaviorValidator.validateName("Late 2 times")).isEqualTo(NameError.INVALID_CHARACTERS)
        assertThat(BehaviorValidator.validateName("Late!")).isEqualTo(NameError.INVALID_CHARACTERS)
    }

    @Test
    fun `points are typed as 1 to 1000 without a sign`() {
        assertThat(BehaviorValidator.validatePoints("1")).isNull()
        assertThat(BehaviorValidator.validatePoints("1000")).isNull()
        assertThat(BehaviorValidator.validatePoints("0")).isEqualTo(PointsError.ZERO)
        assertThat(BehaviorValidator.validatePoints("-5")).isEqualTo(PointsError.NEGATIVE)
        assertThat(BehaviorValidator.validatePoints("1001")).isEqualTo(PointsError.TOO_HIGH)
        assertThat(BehaviorValidator.validatePoints("")).isEqualTo(PointsError.INVALID_NUMBER)
    }

    @Test
    fun `stored points may be negative`() {
        assertThat(BehaviorValidator.validateSignedPoints(-1000)).isNull()
        assertThat(BehaviorValidator.validateSignedPoints(-1001)).isEqualTo(PointsError.TOO_HIGH)
        assertThat(BehaviorValidator.validateSignedPoints(Int.MIN_VALUE)).isEqualTo(PointsError.TOO_HIGH)
        assertThat(BehaviorValidator.validateSignedPoints(0)).isEqualTo(PointsError.ZERO)
    }

    @Test
    fun `a comment is optional and has up to 400 characters`() {
        assertThat(BehaviorValidator.validateComment(null)).isNull()
        assertThat(BehaviorValidator.validateComment("5 minutes late!".padEnd(400, '.'))).isNull()
        assertThat(BehaviorValidator.validateComment("x".repeat(401))).isEqualTo(CommentError.TOO_LONG)
    }

    @Test
    fun `only behavior entries follow the name rule`() {
        val chore = Transaction("t", "f", "u", "p", 5, TransactionType.BONUS, 1L, "Room 2")
        assertThat(BehaviorValidator.validateEntry(chore)).isEqualTo(emptyMap())
        assertThat(BehaviorValidator.validateEntry(chore.copy(behaviorId = "b"))).isEqualTo(mapOf("note" to NameError.INVALID_CHARACTERS))
        assertThat(BehaviorValidator.validateEntry(chore.copy(behaviorId = "b", note = "Kind" + " ".repeat(300)))).isEqualTo(mapOf("note" to NameError.TOO_LONG))
        assertThat(BehaviorValidator.validateEntry(chore.copy(note = "x".repeat(256), amount = 1001)))
            .isEqualTo(mapOf("amount" to EntryError.AMOUNT_OUT_OF_RANGE, "note" to EntryError.NOTE_TOO_LONG))
        assertThat(BehaviorValidator.validateEntry(chore.copy(revertsId = "d"))).isEqualTo(mapOf("behaviorId" to EntryError.MISSING_BEHAVIOR))
        assertThat(BehaviorValidator.validateEntry(chore.copy(behaviorId = "b", note = "Lying", amount = -5)))
            .isEqualTo(mapOf("type" to EntryError.WRONG_TYPE))
    }
}
