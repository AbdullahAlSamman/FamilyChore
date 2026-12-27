package org.aals.family.chore

import org.aals.family.chore.core.domain.discovery.SERVER_ID_TXT_KEY
import kotlin.test.Test
import kotlin.test.assertEquals

class DiscoveryBroadcasterTest {

    private var address = "192.168.1.2"
    private var announceFails = false
    private val events = mutableListOf<String>()

    private val broadcaster = DiscoveryBroadcaster(localAddress = { address }) { ip ->
        if (announceFails) error("no network")
        events += "announce $ip"
        AutoCloseable {
            events += "close $ip"
            error("the old network is gone")
        }
    }

    @Test
    fun `a new address is announced in place of the old one`() {
        broadcaster.refresh()
        broadcaster.refresh()
        address = "192.168.1.7"
        broadcaster.refresh()

        assertEquals(listOf("announce 192.168.1.2", "close 192.168.1.2", "announce 192.168.1.7"), events)
    }

    @Test
    fun `a failed announcement is tried again`() {
        announceFails = true
        broadcaster.refresh()
        announceFails = false
        broadcaster.refresh()

        assertEquals(listOf("announce 192.168.1.2"), events)
    }

    @Test
    fun `the computer's name is announced up to its first dot`() {
        assertEquals("Familys-Mac", announcedName("Familys-Mac"))
        assertEquals("Familys-Mac", announcedName("Familys-Mac.local"))
        assertEquals("pc", announcedName("pc.fritz.box"))
    }

    @Test
    fun `an address or a missing name is never announced as the name`() {
        listOf("192.168.2.186", "fe80::1", "localhost", "localhost.localdomain", " ", null).forEach {
            assertEquals("FamilyChoreServer", announcedName(it), "for $it")
        }
    }

    @Test
    fun `the announcement carries the server id`() {
        assertEquals("server-1", mdnsServiceInfo("host", 8080, "server-1").getPropertyString(SERVER_ID_TXT_KEY))
    }
}
