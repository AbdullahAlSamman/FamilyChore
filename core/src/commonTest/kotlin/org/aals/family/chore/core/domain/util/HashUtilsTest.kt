package org.aals.family.chore.core.domain.util

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import kotlin.test.Test

class HashUtilsTest {

    @Test
    fun `a PIN has one hash in every script`() {
        val hash = "1234".toSha256()

        assertThat("1234".toPinHash()).isEqualTo(hash)
        assertThat("١٢٣٤".toPinHash()).isEqualTo(hash) // Arabic
        assertThat("۱۲۳۴".toPinHash()).isEqualTo(hash) // Persian and Urdu
        assertThat("1٢3٤".toPinHash()).isEqualTo(hash)
        assertThat("4321".toPinHash()).isNotEqualTo(hash)
    }

    @Test
    fun `only digits are changed`() {
        assertThat("٠١٢٣٤٥٦٧٨٩".toAsciiDigits()).isEqualTo("0123456789")
        assertThat("a ب-٧".toAsciiDigits()).isEqualTo("a ب-7")
    }
}
