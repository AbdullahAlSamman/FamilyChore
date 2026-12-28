package org.aals.family.chore.core.domain.validation

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.aals.family.chore.core.domain.validation.RewardValidationError.DescriptionError
import org.aals.family.chore.core.domain.validation.RewardValidationError.PointCostError
import org.aals.family.chore.core.domain.validation.RewardValidationError.TitleError
import kotlin.test.Test

class RewardValidatorTest {

    @Test
    fun `a title has letters and digits of any language and up to 80 characters`() {
        listOf("TV", "30 minutes of games", "رِحلة إلى الحديقة", " Cinema ", "a".repeat(80)).forEach {
            assertThat(RewardValidator.validateTitle(it), it).isNull()
        }
        assertThat(RewardValidator.validateTitle("  ")).isEqualTo(TitleError.EMPTY)
        assertThat(RewardValidator.validateTitle("a".repeat(81))).isEqualTo(TitleError.TOO_LONG)
        assertThat(RewardValidator.validateTitle("Cinema!")).isEqualTo(TitleError.INVALID_CHARACTERS)
        assertThat(RewardValidator.validateTitle("123")).isEqualTo(TitleError.INVALID_CHARACTERS)
    }

    @Test
    fun `a description is optional and has at most 255 characters`() {
        assertThat(RewardValidator.validateDescription("")).isNull()
        assertThat(RewardValidator.validateDescription("!".repeat(255) + " ")).isNull()
        assertThat(RewardValidator.validateDescription("!".repeat(256))).isEqualTo(DescriptionError.TOO_LONG)
    }

    @Test
    fun `a price is a whole number from 1 to 10000`() {
        assertThat(RewardValidator.validatePointCost(" 1 ")).isNull()
        assertThat(RewardValidator.validatePointCost("10000")).isNull()
        assertThat(RewardValidator.validatePointCost("10001")).isEqualTo(PointCostError.TOO_HIGH)
        assertThat(RewardValidator.validatePointCost("0")).isEqualTo(PointCostError.ZERO)
        assertThat(RewardValidator.validatePointCost("-5")).isEqualTo(PointCostError.NEGATIVE)
        assertThat(RewardValidator.validatePointCost("1.5")).isEqualTo(PointCostError.INVALID_NUMBER)
        assertThat(RewardValidator.validatePointCost("")).isEqualTo(PointCostError.INVALID_NUMBER)
    }
}
