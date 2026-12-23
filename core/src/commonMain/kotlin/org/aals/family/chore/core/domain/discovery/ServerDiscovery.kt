package org.aals.family.chore.core.domain.discovery

import kotlinx.coroutines.flow.Flow

interface ServerDiscovery {
    /** Searches while collected; several searches can run at once. */
    fun startDiscovery(): Flow<DiscoveredServer>
}
