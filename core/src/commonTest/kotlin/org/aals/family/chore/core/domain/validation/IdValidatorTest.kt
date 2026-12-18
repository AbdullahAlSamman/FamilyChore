package org.aals.family.chore.core.domain.validation

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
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
}
