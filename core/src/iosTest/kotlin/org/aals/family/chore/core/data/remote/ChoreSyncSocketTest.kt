package org.aals.family.chore.core.data.remote

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import co.touchlab.kermit.Logger
import io.ktor.client.engine.darwin.Darwin
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.aals.family.chore.core.data.repository.FakeTokenStorage
import kotlin.test.Test

/** Uses the real iOS engine: it runs the socket in another coroutine, which a mock engine does not. */
class ChoreSyncSocketTest {

    @Test
    fun `messages arrive one after another over the iOS engine`() = runBlocking {
        val server = embeddedServer(CIO, port = 0, host = "127.0.0.1") {
            install(WebSockets)
            routing {
                webSocket("/family/f1/chores/ws") {
                    send(Frame.Text("""{"event":"SUBSCRIBED"}"""))
                    send(Frame.Text("""{"event":"REWARDS_CHANGED"}"""))
                    awaitCancellation()
                }
            }
        }.startSuspend()
        val port = server.engine.resolvedConnectors().first().port
        val address = object : BaseUrlProvider {
            override suspend fun getBaseUrl() = "http://127.0.0.1:$port"
        }
        val logger = Logger.withTag("Test")
        val client = HttpClientFactory.create(Darwin.create(), address, FakeTokenStorage(), logger)
        try {
            ChoreDataSource(client, address, logger).observeChoreSync("f1").test {
                assertThat(awaitItem()).isEqualTo(ChoreSyncMessage.Subscribed)
                assertThat(awaitItem()).isEqualTo(ChoreSyncMessage.RewardsChanged)
                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            client.close()
            server.stop(0, 0)
        }
    }
}
