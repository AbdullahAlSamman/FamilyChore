package org.aals.family.chore

import co.touchlab.kermit.Logger
import kotlinx.coroutines.delay
import org.aals.family.chore.core.domain.discovery.SERVER_ID_TXT_KEY
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Announces the server by mDNS and does so again when the computer's address changes, so the apps can find it there. */
class DiscoveryBroadcaster(
    private val localAddress: () -> String = ::localIpv4Address,
    private val announce: (ipAddress: String) -> AutoCloseable,
) {
    private var announcedAddress: String? = null
    private var announcement: AutoCloseable? = null

    suspend fun run(interval: Duration = CHECK_INTERVAL) {
        while (true) {
            refresh()
            delay(interval)
        }
    }

    /** A failed announcement is tried again by the next call. */
    internal fun refresh() {
        val address = localAddress()
        if (address == announcedAddress) return
        stop()
        try {
            announcement = announce(address)
            announcedAddress = address
        } catch (e: Exception) {
            Logger.e(e) { "Could not announce the server on $address" }
        }
    }

    private fun stop() {
        try {
            announcement?.close()
        } catch (e: Exception) {
            Logger.w(e) { "Could not end the announcement on $announcedAddress" }
        }
        announcement = null
        announcedAddress = null
    }

    private companion object {
        val CHECK_INTERVAL = 15.seconds
    }
}

internal fun mdnsServiceInfo(hostName: String, port: Int, serverId: String): ServiceInfo =
    ServiceInfo.create("_familychore._tcp.local.", hostName, port, 0, 0, mapOf(SERVER_ID_TXT_KEY to serverId))

internal fun announceByMdns(ipAddress: String, port: Int, serverId: String): AutoCloseable {
    val address = InetAddress.getByName(ipAddress)
    val hostName = address.hostName ?: "FamilyChoreServer"
    val jmdns = JmDNS.create(address)
    try {
        jmdns.registerService(mdnsServiceInfo(hostName, port, serverId))
    } catch (e: Exception) {
        jmdns.close()
        throw e
    }
    Logger.i { "Broadcasting FamilyChore server ($hostName) on $ipAddress:$port" }
    return AutoCloseable { jmdns.close() } // also unregisters the service
}

/** The first IPv4 address of a running network, else the loopback address. */
private fun localIpv4Address(): String = try {
    NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { !it.isLoopback && it.isUp }
        .flatMap { it.inetAddresses.asSequence() }
        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
        ?.hostAddress
} catch (e: Exception) {
    null
} ?: "127.0.0.1"
