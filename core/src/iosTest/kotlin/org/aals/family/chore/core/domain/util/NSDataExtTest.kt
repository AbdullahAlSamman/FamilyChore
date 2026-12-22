package org.aals.family.chore.core.domain.util

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.cinterop.BetaInteropApi
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import kotlin.test.Test

class NSDataExtTest {

    @OptIn(BetaInteropApi::class)
    @Test
    fun `copies every byte`() {
        val data = NSString.create(string = "QR-ok").dataUsingEncoding(NSUTF8StringEncoding)!!
        assertThat(data.toByteArray().decodeToString()).isEqualTo("QR-ok")
    }

    @Test
    fun `empty data gives an empty array`() {
        assertThat(NSData().toByteArray()).isEmpty()
    }
}
