package org.aals.family.chore.core.domain.discovery

import kotlinx.serialization.Serializable

@Serializable
data class DiscoveredServer(
    /** Null if the announcement has no name. */
    val name: String?,
    val url: String,
    /** Null from a server older than the id. */
    val id: String? = null
)
