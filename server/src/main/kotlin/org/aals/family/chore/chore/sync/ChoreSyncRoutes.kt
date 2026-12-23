package org.aals.family.chore.chore.sync

import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.close
import io.ktor.websocket.CloseReason
import kotlinx.coroutines.channels.consumeEach
import co.touchlab.kermit.Logger
import org.aals.family.chore.auth.AUTH_BEARER
import org.aals.family.chore.auth.CallerPrincipal

fun Route.choreSyncRoutes(sessionManager: ChoreSessionManager) = authenticate(AUTH_BEARER) {
    route("/family/{familyId}/chores/ws") {
        webSocket {
            val familyId = call.parameters["familyId"]
            if (familyId == null) {
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Missing familyId"))
                return@webSocket
            }
            // The upgrade already passed authentication; only a signed-in user of this family may listen.
            val caller = call.principal<CallerPrincipal>()
            if (caller !is CallerPrincipal.User || caller.familyId != familyId) {
                Logger.w { "Closed chore WebSocket for family $familyId: no user session of this family (caller family ${caller?.familyId})" }
                close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not allowed"))
                return@webSocket
            }

            try {
                sessionManager.addSession(familyId, this)
                // Keep the connection open and consume incoming messages (if any, like keep-alives)
                incoming.consumeEach { frame ->
                    // Just log or handle pings if needed
                    Logger.d { "Received frame from client for family $familyId" }
                }
            } catch (e: Exception) {
                Logger.e(e) { "WebSocket connection closed with error for family $familyId" }
            } finally {
                sessionManager.removeSession(familyId, this)
            }
        }
    }
}
