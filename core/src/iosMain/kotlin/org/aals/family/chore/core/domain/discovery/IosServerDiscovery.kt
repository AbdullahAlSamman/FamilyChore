package org.aals.family.chore.core.domain.discovery

import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import org.aals.family.chore.core.domain.util.toByteArray
import platform.Foundation.NSData
import platform.Foundation.NSNetService
import platform.Foundation.NSNetServiceBrowser
import platform.Foundation.NSNetServiceBrowserDelegateProtocol
import platform.Foundation.NSNetServiceDelegateProtocol
import platform.darwin.NSObject

/**
 * Bonjour discovery of `_familychore._tcp` with `NSNetServiceBrowser`, resolved to `http://<ipv4>:<port>` like
 * Android and desktop. Needs `NSBonjourServices` + `NSLocalNetworkUsageDescription` in Info.plist (iOS asks for
 * local-network access on first use). Runs on the main run loop; browser, delegates and services in resolution are
 * held strongly because Foundation keeps only weak references to them.
 */
class IosServerDiscovery : ServerDiscovery {

    override fun startDiscovery(): Flow<DiscoveredServer> = callbackFlow {
        val search = Search(onFound = { trySend(it) })
        search.start()
        awaitClose { search.stop() }
    }.flowOn(Dispatchers.Main)

    private class Search(private val onFound: (DiscoveredServer) -> Unit) {
        private val browser = NSNetServiceBrowser()
        private val resolving = mutableListOf<NSNetService>()
        private val resolveDelegate = ResolveDelegate(::onResolved)
        private val browserDelegate = BrowserDelegate { service ->
            resolving += service
            service.delegate = resolveDelegate
            service.resolveWithTimeout(RESOLVE_TIMEOUT_SECONDS)
        }

        fun start() {
            browser.delegate = browserDelegate
            browser.searchForServicesOfType(SERVICE_TYPE, inDomain = DOMAIN)
        }

        fun stop() {
            browser.stop()
            resolving.forEach { it.stop() }
            resolving.clear()
        }

        private fun onResolved(service: NSNetService) {
            resolving.remove(service)
            val host = service.addresses.orEmpty()
                .filterIsInstance<NSData>()
                .firstNotNullOfOrNull { ipv4FromSockaddr(it.toByteArray()) }
            val port = service.port.toInt()
            if (host != null && port > 0) {
                onFound(DiscoveredServer(name = service.name, url = "http://$host:$port", id = service.serverId()))
            } else {
                Logger.w { "mDNS: ${service.name} resolved without an IPv4 address" }
            }
        }

        private fun NSNetService.serverId(): String? {
            val record = TXTRecordData() ?: return null
            return (NSNetService.dictionaryFromTXTRecordData(record)[SERVER_ID_TXT_KEY] as? NSData)?.toByteArray()?.decodeToString()
        }
    }

    private class BrowserDelegate(
        private val onFound: (NSNetService) -> Unit
    ) : NSObject(), NSNetServiceBrowserDelegateProtocol {
        override fun netServiceBrowser(browser: NSNetServiceBrowser, didFindService: NSNetService, moreComing: Boolean) {
            onFound(didFindService)
        }
    }

    private class ResolveDelegate(
        private val onResolved: (NSNetService) -> Unit
    ) : NSObject(), NSNetServiceDelegateProtocol {
        override fun netServiceDidResolveAddress(sender: NSNetService) {
            onResolved(sender)
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_familychore._tcp."
        const val DOMAIN = "local."
        const val RESOLVE_TIMEOUT_SECONDS = 5.0
    }
}

private const val AF_INET: Byte = 2

/**
 * Dotted IPv4 from a BSD `sockaddr` (`sin_len`, `sin_family`, `sin_port`, `sin_addr`), or `null` for IPv6/short data.
 */
internal fun ipv4FromSockaddr(bytes: ByteArray): String? {
    if (bytes.size < 8 || bytes[1] != AF_INET) return null
    return (4..7).joinToString(".") { (bytes[it].toInt() and 0xFF).toString() }
}
