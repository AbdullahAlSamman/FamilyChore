package org.aals.family.chore

import co.touchlab.kermit.Logger
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import org.aals.family.chore.auth.PairingManager
import org.aals.family.chore.auth.PinAttemptLimiter
import org.aals.family.chore.auth.configureAuthentication
import org.aals.family.chore.auth.pairingRoutes
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlin.time.Duration.Companion.seconds
import org.aals.family.chore.behavior.behaviorRoutes
import org.aals.family.chore.chore.ChoreScheduler
import org.aals.family.chore.chore.choreRoutes
import org.aals.family.chore.chore.photoProofRoutes
import org.aals.family.chore.chore.sync.ChoreSessionManager
import org.aals.family.chore.chore.sync.choreSyncRoutes
import org.aals.family.chore.storage.local.LocalDiskFileStorage
import java.io.File
import org.aals.family.chore.data.local.DatabaseFactory
import org.aals.family.chore.data.repository.SqlAuthTokenRepository
import org.aals.family.chore.data.repository.SqlBehaviorRepository
import org.aals.family.chore.data.repository.SqlChoreRepository
import org.aals.family.chore.data.repository.SqlFamilyRepository
import org.aals.family.chore.data.repository.SqlTransactionRepository
import org.aals.family.chore.transaction.transactionRoutes

fun main() {
    val port = 8080
    
    DatabaseFactory.init()
    
    Logger.i { "Starting FamilyChore Server on port $port" }
    
    val broadcaster = DiscoveryBroadcaster()
    broadcaster.start(port)

    embeddedServer(Netty, port = port, host = "0.0.0.0", module = Application::module)
        .start(wait = true)
}

fun Application.module() {
    install(ContentNegotiation) {
        json()
    }
    install(WebSockets) {
        pingPeriod = 15.seconds
        timeout = 15.seconds
        maxFrameSize = 64 * 1024L
        masking = false
    }

    val familyRepository = SqlFamilyRepository()
    val authTokenRepository = SqlAuthTokenRepository()
    val transactionRepository = SqlTransactionRepository()
    val choreRepository = SqlChoreRepository()
    val behaviorRepository = SqlBehaviorRepository()
    val pairingManager = PairingManager()
    val sessionManager = ChoreSessionManager()
    val fileStorage = LocalDiskFileStorage(File("data/storage"))
    configureAuthentication(authTokenRepository, familyRepository)
    // With a server, recurring chores are kept up here: a child session may not reject or create chores.
    val choreScheduler = ChoreScheduler(choreRepository, familyRepository, sessionManager)
    choreScheduler.start(this)

    routing {
        get("/") {
            call.respondText("FamilyChore Server Running")
        }

        pairingRoutes(familyRepository, pairingManager, authTokenRepository, PinAttemptLimiter(), sessionManager)
        transactionRoutes(transactionRepository, familyRepository, behaviorRepository, sessionManager)
        behaviorRoutes(behaviorRepository, sessionManager)
        choreRoutes(choreRepository, familyRepository, sessionManager, fileStorage, choreScheduler)
        choreSyncRoutes(sessionManager)
        photoProofRoutes(choreRepository, sessionManager, fileStorage)
    }
}
