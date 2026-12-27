package org.aals.family.chore

import co.touchlab.kermit.Logger
import kotlinx.coroutines.delay
import org.aals.family.chore.core.domain.discovery.SERVER_ID_TXT_KEY
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.UnknownHostException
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

internal fun mdnsServiceInfo(name: String, port: Int, serverId: String): ServiceInfo =
    ServiceInfo.create("_familychore._tcp.local.", name, port, 0, 0, mapOf(SERVER_ID_TXT_KEY to serverId))

/** The name the apps show for this server: the computer's name up to the first dot, where mDNS would cut it. */
internal fun announcedName(computerName: String?): String {
    val name = computerName?.trim().orEmpty()
    val isIpAddress = ':' in name || (name.isNotEmpty() && name.all { it.isDigit() || it == '.' })
    return name.substringBefore('.')
        .takeUnless { isIpAddress || it.isBlank() || it.equals("localhost", ignoreCase = true) }
        ?: DEFAULT_SERVER_NAME
}

private fun computerName(): String? = try {
    InetAddress.getLocalHost().hostName
} catch (e: UnknownHostException) {
    Logger.w(e) { "The computer's name is not known; announcing $DEFAULT_SERVER_NAME" }
    null
}

private const val DEFAULT_SERVER_NAME = "FamilyChoreServer"

internal fun announceByMdns(ipAddress: String, port: Int, serverId: String): AutoCloseable {
    val address = InetAddress.getByName(ipAddress)
    val name = announcedName(computerName())
    val jmdns = JmDNS.create(address)
    try {
        jmdns.registerService(mdnsServiceInfo(name, port, serverId))
    } catch (e: Exception) {
        jmdns.close()
        throw e
    }
    Logger.i { "Broadcasting FamilyChore server ($name) on $ipAddress:$port" }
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
