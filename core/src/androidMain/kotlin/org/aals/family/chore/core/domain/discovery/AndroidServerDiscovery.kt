package org.aals.family.chore.core.domain.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import co.touchlab.kermit.Logger
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

class AndroidServerDiscovery(
    context: Context
) : ServerDiscovery {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager

    override fun startDiscovery(): Flow<DiscoveredServer> = callbackFlow {
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Logger.w { "mDNS search not started: error $errorCode" }
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
                Logger.w { "mDNS search not stopped: error $errorCode" }
            }

            override fun onDiscoveryStarted(serviceType: String?) {}

            override fun onDiscoveryStopped(serviceType: String?) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                if (serviceInfo?.serviceType == SERVICE_TYPE) found.trySend(serviceInfo)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
        }

        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)

        launch {
            // One at a time: Android can refuse to resolve two services at once.
            for (service in found) resolve(service)?.toDiscoveredServer()?.let { send(it) }
        }

        awaitClose {
            try {
                nsdManager.stopServiceDiscovery(listener)
            } catch (e: IllegalArgumentException) {
                Logger.w(e) { "mDNS search was not running" }
            }
        }
    }

    /** Tries again when another search is resolving at the same moment. */
    private suspend fun resolve(service: NsdServiceInfo): NsdServiceInfo? {
        repeat(RESOLVE_ATTEMPTS) {
            resolveOnce(service)?.let { return it }
            delay(RESOLVE_RETRY_DELAY)
        }
        Logger.w { "mDNS: ${service.serviceName} not resolved" }
        return null
    }

    @Suppress("DEPRECATION") // The replacement needs API 34.
    private suspend fun resolveOnce(service: NsdServiceInfo): NsdServiceInfo? = suspendCancellableCoroutine { continuation ->
        nsdManager.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) = continuation.resume(null)

            override fun onServiceResolved(serviceInfo: NsdServiceInfo?) = continuation.resume(serviceInfo)
        })
    }

    private fun NsdServiceInfo.toDiscoveredServer(): DiscoveredServer? {
        @Suppress("DEPRECATION")
        val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) hostAddresses else listOfNotNull(host)
        val ipv4 = addresses.firstOrNull { it is Inet4Address }?.hostAddress
        if (ipv4 == null) {
            Logger.w { "mDNS: $serviceName resolved without an IPv4 address" }
            return null
        }
        return DiscoveredServer(
            name = serviceName ?: "Unknown Server",
            url = "http://$ipv4:$port",
            id = attributes[SERVER_ID_TXT_KEY]?.decodeToString()
        )
    }

    private companion object {
        const val SERVICE_TYPE = "_familychore._tcp."
        const val RESOLVE_ATTEMPTS = 3
        val RESOLVE_RETRY_DELAY = 500.milliseconds
    }
}
