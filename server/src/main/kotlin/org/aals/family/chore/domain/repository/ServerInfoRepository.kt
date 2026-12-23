package org.aals.family.chore.domain.repository

interface ServerInfoRepository {
    /** The id of this server's data, created once: the apps recognise their server by it at a new address. */
    suspend fun getOrCreateServerId(): String
}
