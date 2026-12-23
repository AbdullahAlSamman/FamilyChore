package org.aals.family.chore

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.aals.family.chore.core.domain.discovery.SERVER_ID_HEADER
import kotlin.test.*

class ApplicationTest {

    @Test
    fun testRoot() = testApplication {
        application {
            module()
        }
        val response = client.get("/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("FamilyChore Server Running", response.bodyAsText())
        assertNull(response.headers[SERVER_ID_HEADER])
    }

    @Test
    fun `anyone can read the server id`() = testApplication {
        application { module("server-1") }

        assertEquals("server-1", client.get("/").headers[SERVER_ID_HEADER])
    }
}