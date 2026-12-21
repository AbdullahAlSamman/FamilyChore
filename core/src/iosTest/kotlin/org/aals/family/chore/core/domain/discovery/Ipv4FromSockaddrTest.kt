package org.aals.family.chore.core.domain.discovery

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlin.test.Test

class Ipv4FromSockaddrTest {

    /** `sockaddr_in`: len 16, AF_INET 2, port 8080 big-endian, 192.168.1.20, 8 zero bytes. */
    private val ipv4 = byteArrayOf(16, 2, 0x1F, 0x90.toByte(), 192.toByte(), 168.toByte(), 1, 20, 0, 0, 0, 0, 0, 0, 0, 0)

    @Test
    fun `ipv4 sockaddr gives the dotted address`() {
        assertThat(ipv4FromSockaddr(ipv4)).isEqualTo("192.168.1.20")
    }

    @Test
    fun `bytes above 127 are read unsigned`() {
        val bytes = ipv4.copyOf().also { it[4] = 255.toByte(); it[7] = 254.toByte() }
        assertThat(ipv4FromSockaddr(bytes)).isEqualTo("255.168.1.254")
    }

    @Test
    fun `ipv6 sockaddr is skipped`() {
        val ipv6 = ByteArray(28).also { it[0] = 28; it[1] = 30 } // AF_INET6 on Darwin
        assertThat(ipv4FromSockaddr(ipv6)).isNull()
    }

    @Test
    fun `truncated data is skipped`() {
        assertThat(ipv4FromSockaddr(byteArrayOf(16, 2, 0x1F))).isNull()
    }
}
