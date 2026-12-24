package org.aals.family.chore.core.domain.validation

import org.aals.family.chore.core.domain.model.BehaviorDefaults
import org.aals.family.chore.core.domain.model.Recurrence
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class ChoreValidatorTest {

    @Test
    fun `a chore cannot be named like a default behavior`() {
        BehaviorDefaults.names.forEach {
            assertThat(ChoreValidator.validateName(it)).isEqualTo(ChoreValidationError.NameError.IS_BEHAVIOR)
        }
        assertThat(ChoreValidator.validateName(" helping OTHERS ")).isEqualTo(ChoreValidationError.NameError.IS_BEHAVIOR)
        assertThat(ChoreValidator.validateName("Helping others cook")).isNull()
    }

    // --- validateName ---

    @Test
    fun `validateName returns null for valid name`() {
        val result = ChoreValidator.validateName("Clean Room")
        assertThat(result).isNull()
    }

    @Test
    fun `validateName returns EMPTY for blank name`() {
        val result = ChoreValidator.validateName("")
        assertThat(result).isEqualTo(ChoreValidationError.NameError.EMPTY)
    }

    @Test
    fun `validateName returns TOO_SHORT for short name`() {
        val result = ChoreValidator.validateName("AB")
        assertThat(result).isEqualTo(ChoreValidationError.NameError.TOO_SHORT)
    }

    @Test
    fun `validateName returns TOO_LONG for 81 char name`() {
        val result = ChoreValidator.validateName("a".repeat(81))
        assertThat(result).isEqualTo(ChoreValidationError.NameError.TOO_LONG)
    }

    @Test
    fun `validateName returns null for 80 char name`() {
        val result = ChoreValidator.validateName("a".repeat(80))
        assertThat(result).isNull()
    }

    @Test
    fun `validateName returns INVALID_CHARACTERS for special characters`() {
        val result = ChoreValidator.validateName("Clean!")
        assertThat(result).isEqualTo(ChoreValidationError.NameError.INVALID_CHARACTERS)
    }

    @Test
    fun `validateName accepts non-latin letters`() {
        val result = ChoreValidator.validateName("تنظيف الغرفة")
        assertThat(result).isNull()
    }

    @Test
    fun `validateName accepts vowel marks`() {
        assertThat(ChoreValidator.validateName("ترتيب الغُرفة 2")).isNull()
    }

    @Test
    fun `validateName returns null for name with numbers and letters`() {
        val result = ChoreValidator.validateName("Chore 101")
        assertThat(result).isNull()
    }

    // --- validatePoints ---

    @Test
    fun `validatePoints returns null for valid points`() {
        val result = ChoreValidator.validatePoints(50)
        assertThat(result).isNull()
    }

    @Test
    fun `validatePoints returns null for 1 point`() {
        val result = ChoreValidator.validatePoints(1)
        assertThat(result).isNull()
    }

    @Test
    fun `validatePoints returns null for 1000 points`() {
        val result = ChoreValidator.validatePoints(1000)
        assertThat(result).isNull()
    }

    @Test
    fun `validatePoints returns TOO_HIGH for 1001 points`() {
        val result = ChoreValidator.validatePoints(1001)
        assertThat(result).isEqualTo(ChoreValidationError.PointsError.TOO_HIGH)
    }

    @Test
    fun `validatePoints returns ZERO for 0 points`() {
        val result = ChoreValidator.validatePoints(0)
        assertThat(result).isEqualTo(ChoreValidationError.PointsError.ZERO)
    }

    @Test
    fun `validatePoints returns NEGATIVE for negative points`() {
        val result = ChoreValidator.validatePoints(-10)
        assertThat(result).isEqualTo(ChoreValidationError.PointsError.NEGATIVE)
    }

    // --- validateAssignee ---

    @Test
    fun `validateAssignee returns null for valid assignee`() {
        val result = ChoreValidator.validateAssignee("user123")
        assertThat(result).isNull()
    }

    @Test
    fun `validateAssignee returns MISSING for null assignee`() {
        val result = ChoreValidator.validateAssignee(null)
        assertThat(result).isEqualTo(ChoreValidationError.AssigneeError.MISSING)
    }

    @Test
    fun `validateAssignee returns MISSING for blank assignee`() {
        val result = ChoreValidator.validateAssignee("")
        assertThat(result).isEqualTo(ChoreValidationError.AssigneeError.MISSING)
    }

    // --- validatePoints as typed ---

    @Test
    fun `typed points must be a whole number`() {
        listOf("", " ", "ten", "1.5", "99999999999").forEach {
            assertThat(ChoreValidator.validatePoints(it)).isEqualTo(ChoreValidationError.PointsError.INVALID_NUMBER)
        }
    }

    @Test
    fun `typed points follow the same limits as numbers`() {
        assertThat(ChoreValidator.validatePoints(" 10 ")).isNull()
        assertThat(ChoreValidator.validatePoints("1000")).isNull()
        assertThat(ChoreValidator.validatePoints("0")).isEqualTo(ChoreValidationError.PointsError.ZERO)
        assertThat(ChoreValidator.validatePoints("-1")).isEqualTo(ChoreValidationError.PointsError.NEGATIVE)
        assertThat(ChoreValidator.validatePoints("1001")).isEqualTo(ChoreValidationError.PointsError.TOO_HIGH)
    }

    // --- validateIconName ---

    @Test
    fun `validateIconName returns null for no icon and for exactly the max length`() {
        assertThat(ChoreValidator.validateIconName(null)).isNull()
        assertThat(ChoreValidator.validateIconName("x".repeat(ChoreValidator.ICON_NAME_MAX_LENGTH))).isNull()
    }

    @Test
    fun `validateIconName returns TOO_LONG one character over the max length`() {
        assertThat(ChoreValidator.validateIconName("x".repeat(ChoreValidator.ICON_NAME_MAX_LENGTH + 1)))
            .isEqualTo(ChoreValidationError.IconNameError.TOO_LONG)
    }

    @Test
    fun `validatePresetIcon takes a preset or a removal but no file name`() {
        assertThat(ChoreValidator.validatePresetIcon("bundled:clean")).isNull()
        assertThat(ChoreValidator.validatePresetIcon("bundled:")).isNull()
        for (other in listOf("", "photo.jpg", "/data/files/photo.jpg")) {
            assertThat(ChoreValidator.validatePresetIcon(other)).isEqualTo(ChoreValidationError.IconNameError.NOT_A_PRESET)
        }
        assertThat(ChoreValidator.validatePresetIcon("bundled:" + "x".repeat(ChoreValidator.ICON_NAME_MAX_LENGTH)))
            .isEqualTo(ChoreValidationError.IconNameError.TOO_LONG)
    }

    // --- validateActiveDays ---

    @Test
    fun `only a weekly chore needs a day`() {
        assertThat(ChoreValidator.validateActiveDays(Recurrence.WEEKLY, emptyList())).isEqualTo(ChoreValidationError.ActiveDaysError.MISSING)
        assertThat(ChoreValidator.validateActiveDays(Recurrence.WEEKLY, listOf(1, 7))).isNull()
        Recurrence.entries.filter { it != Recurrence.WEEKLY }.forEach {
            assertThat(ChoreValidator.validateActiveDays(it, emptyList())).isNull()
        }
    }

    @Test
    fun `days outside Monday to Sunday and repeated days are refused`() {
        assertThat(ChoreValidator.validateActiveDays(Recurrence.WEEKLY, listOf(1, 1)))
            .isEqualTo(ChoreValidationError.ActiveDaysError.INVALID_DAY)
        listOf(0, 8, -1).forEach {
            assertThat(ChoreValidator.validateActiveDays(Recurrence.WEEKLY, listOf(1, it)))
                .isEqualTo(ChoreValidationError.ActiveDaysError.INVALID_DAY)
        }
    }

    // --- validatePenalty ---

    @Test
    fun `a penalty is a whole number from 0 to 1000`() {
        listOf("0", " 5 ", "1000").forEach { assertThat(ChoreValidator.validatePenalty(it)).isNull() }
        assertThat(ChoreValidator.validatePenalty("-1")).isEqualTo(ChoreValidationError.PenaltyError.NEGATIVE)
        assertThat(ChoreValidator.validatePenalty("1001")).isEqualTo(ChoreValidationError.PenaltyError.TOO_HIGH)
        listOf("", "five", "1.5").forEach {
            assertThat(ChoreValidator.validatePenalty(it)).isEqualTo(ChoreValidationError.PenaltyError.INVALID_NUMBER)
        }
    }
}
