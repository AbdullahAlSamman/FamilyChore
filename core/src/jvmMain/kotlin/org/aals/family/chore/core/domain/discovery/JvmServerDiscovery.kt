package org.aals.family.chore.core.domain.discovery

import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceListener

class JvmServerDiscovery : ServerDiscovery {

    // JmDNS blocks while it starts and closes.
    override fun startDiscovery(): Flow<DiscoveredServer> = callbackFlow {
        val jmdns = try {
            JmDNS.create(InetAddress.getLocalHost())
        } catch (e: IOException) {
            Logger.w(e) { "mDNS on the local address failed; using the default network" }
            JmDNS.create()
        }

        jmdns.addServiceListener("_familychore._tcp.local.", object : ServiceListener {
            override fun serviceAdded(event: ServiceEvent) {
                jmdns.requestServiceInfo(event.type, event.name)
            }

            override fun serviceRemoved(event: ServiceEvent) {}

            override fun serviceResolved(event: ServiceEvent) {
                val info = event.info
                val ipv4 = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
                trySend(DiscoveredServer(event.name, "http://$ipv4:${info.port}", info.getPropertyString(SERVER_ID_TXT_KEY)))
            }
        })

        awaitClose { jmdns.close() }
    }.flowOn(Dispatchers.IO)
}
