package org.aals.family.chore.feature.auth.presentation.discovery

import org.aals.family.chore.core.domain.discovery.DiscoveredServer
import org.aals.family.chore.core.presentation.UiText

sealed interface ServerDiscoveryState {
    /** Scan results and manual-entry form share one screen, so scanning is a field. */
    data class Content(
        val discoveredServers: List<DiscoveredServer> = emptyList(),
        val isScanning: Boolean = false,
        val manualUrl: String = "http://10.0.2.2:8080",
        val isErrorMode: Boolean = false,
        val urlError: UiText? = null
    ) : ServerDiscoveryState
}
