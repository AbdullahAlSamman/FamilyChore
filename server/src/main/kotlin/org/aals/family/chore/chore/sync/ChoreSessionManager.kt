package org.aals.family.chore.chore.sync

import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.send
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.aals.family.chore.core.data.remote.dto.ChoreDto
import org.aals.family.chore.core.data.remote.dto.SyncEvent
import org.aals.family.chore.core.data.remote.dto.SyncEventDto
import co.touchlab.kermit.Logger

class ChoreSessionManager {
    // familyId -> Set of connections
    private val sessions = mutableMapOf<String, MutableSet<DefaultWebSocketSession>>()
    private val mutex = Mutex()

    suspend fun addSession(familyId: String, session: DefaultWebSocketSession) {
        mutex.withLock {
            sessions.getOrPut(familyId) { mutableSetOf() }.add(session)
        }
        Logger.i { "Added WebSocket session for family $familyId" }
        // After registering, so no change falls between the app's pull and the first broadcast.
        session.send(Frame.Text(Json.encodeToString(SyncEventDto(SyncEvent.SUBSCRIBED))))
    }

    suspend fun removeSession(familyId: String, session: DefaultWebSocketSession) {
        mutex.withLock {
            val familySessions = sessions[familyId]
            if (familySessions != null) {
                familySessions.remove(session)
                if (familySessions.isEmpty()) {
                    sessions.remove(familyId)
                }
            }
        }
        Logger.i { "Removed WebSocket session for family $familyId" }
    }

    suspend fun broadcastChoreUpdate(familyId: String, chore: ChoreDto) {
        broadcast(familyId, Json.encodeToString(chore), "chore update")
    }

    /** Tells the family's apps to pull the ledger; carries no amounts. */
    suspend fun broadcastLedgerChange(familyId: String) {
        broadcast(familyId, Json.encodeToString(SyncEventDto(SyncEvent.LEDGER_CHANGED)), "ledger change")
    }

    /** Tells the family's apps to pull the behavior list. */
    suspend fun broadcastBehaviorsChange(familyId: String) {
        broadcast(familyId, Json.encodeToString(SyncEventDto(SyncEvent.BEHAVIORS_CHANGED)), "behavior list change")
    }

    /** Tells the family's apps to pull the rewards and requests; says nothing about them, as siblings get it too. */
    suspend fun broadcastRewardsChange(familyId: String) {
        broadcast(familyId, Json.encodeToString(SyncEventDto(SyncEvent.REWARDS_CHANGED)), "reward change")
    }

    /** Tells the family's apps to pull the members. */
    suspend fun broadcastMembersChange(familyId: String) {
        broadcast(familyId, Json.encodeToString(SyncEventDto(SyncEvent.MEMBERS_CHANGED)), "member change")
    }

    private suspend fun broadcast(familyId: String, message: String, what: String) {
        val familySessions = mutex.withLock { sessions[familyId]?.toList() ?: emptyList() }
        Logger.i { "Broadcasting $what to ${familySessions.size} sessions for family $familyId" }
        familySessions.forEach { session ->
            try {
                session.send(Frame.Text(message))
            } catch (e: Exception) {
                Logger.e(e) { "Error sending message to session" }
            }
        }
    }
}
