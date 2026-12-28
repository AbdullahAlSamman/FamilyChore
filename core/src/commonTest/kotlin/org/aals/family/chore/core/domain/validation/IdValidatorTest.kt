package org.aals.family.chore.core.domain.validation

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlinx.datetime.LocalDate
import org.aals.family.chore.core.domain.model.recurringInstanceId
import org.aals.family.chore.core.domain.usecase.giveBackId
import org.aals.family.chore.core.domain.util.randomUUID
import kotlin.test.Test

class IdValidatorTest {

    @Test
    fun `validate returns null for a UUID`() {
        assertThat(IdValidator.validate(randomUUID())).isNull()
    }

    @Test
    fun `validate returns null for exactly MAX_LENGTH characters`() {
        assertThat(IdValidator.validate("a".repeat(IdValidator.MAX_LENGTH))).isNull()
    }

    @Test
    fun `validate returns TOO_LONG for MAX_LENGTH plus one characters`() {
        assertThat(IdValidator.validate("a".repeat(IdValidator.MAX_LENGTH + 1)))
            .isEqualTo(IdValidationError.TOO_LONG)
    }

    @Test
    fun `validate returns TOO_LONG for the old concatenated chore id format`() {
        val oldId = "chore_${randomUUID()}_1734500000000"
        assertThat(IdValidator.validate(oldId)).isEqualTo(IdValidationError.TOO_LONG)
    }

    @Test
    fun `validate returns BLANK for empty and whitespace ids`() {
        assertThat(IdValidator.validate("")).isEqualTo(IdValidationError.BLANK)
        assertThat(IdValidator.validate("   ")).isEqualTo(IdValidationError.BLANK)
    }

    @Test
    fun `a reward request id is made of letters - digits and hyphens`() {
        assertThat(IdValidator.validateRewardRequestId(randomUUID())).isNull()
        assertThat(IdValidator.validateRewardRequestId(randomUUID().uppercase())).isNull()
        assertThat(IdValidator.validateRewardRequestId(" ")).isEqualTo(IdValidationError.BLANK)
        assertThat(IdValidator.validateRewardRequestId("a".repeat(IdValidator.MAX_LENGTH + 1))).isEqualTo(IdValidationError.TOO_LONG)
        for (id in listOf("q?", "q#", "a/b", "q%3F", "..", "q 1", "é", "٣")) {
            assertThat(IdValidator.validateRewardRequestId(id), id).isEqualTo(IdValidationError.INVALID_CHARACTERS)
        }
    }

    @Test
    fun `a reward request cannot take the id of a later recurring chore or give-back`() {
        val chore = recurringInstanceId("t1", LocalDate(2026, 12, 29))

        assertThat(IdValidator.validate(chore)).isNull()
        assertThat(IdValidator.validateRewardRequestId(chore)).isEqualTo(IdValidationError.INVALID_CHARACTERS)
        assertThat(IdValidator.validateRewardRequestId(giveBackId("d1"))).isEqualTo(IdValidationError.INVALID_CHARACTERS)
    }
}
