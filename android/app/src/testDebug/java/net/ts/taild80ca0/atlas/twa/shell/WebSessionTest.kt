package net.ts.taild80ca0.atlas.twa.shell

import kotlinx.coroutines.runBlocking
import net.ts.taild80ca0.atlas.twa.access.AccessCredential
import net.ts.taild80ca0.atlas.twa.access.ServerEndpoint
import net.ts.taild80ca0.atlas.twa.online.OnlineAccess
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionTest {
    private val server = MockWebServer().apply { start() }
    private var credential: AccessCredential? = AccessCredential(1, "test-only-token")
    private var refused = 0
    private val access = object : OnlineAccess {
        override suspend fun credential() = credential
        override suspend fun reportUnauthorized(credential: AccessCredential) { refused++ }
    }
    private val stored = mutableListOf<String>()
    private val cookies = object : WebCookies {
        override fun get(name: String) = stored.lastOrNull { it.startsWith("$name=") }?.substringAfter('=')?.substringBefore(';')
        override fun store(header: String) { stored += header }
        override fun remove(name: String) { stored.removeAll { it.startsWith("$name=") } }
    }
    private val session = WebSession(ServerEndpoint.parse(server.url("/").toString()), access, cookies)

    @After fun stop() { server.shutdown() }

    @Test fun theCredentialGoesInTheHeaderAndTheCookieIsKeptAsItCame() = runBlocking {
        val cookie = "alva_access=cifrado; path=/; expires=Sun, 31 Jan 2027 12:00:00 GMT; secure; HttpOnly; SameSite=Lax"
        // Rack 3 sends header names in lower case.
        server.enqueue(MockResponse().setResponseCode(204).addHeader("set-cookie", "outro=1; path=/").addHeader("set-cookie", cookie))
        assertFalse(session.exists)

        assertEquals(SessionResult.Opened, session.open())

        assertEquals(listOf(cookie), stored)
        assertTrue(session.exists)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/web_session", request.path)
        assertEquals("Bearer test-only-token", request.getHeader("Authorization"))
        assertEquals(0, request.bodySize)
    }

    @Test fun aRefusedCredentialAsksForThePasswordAgain() = runBlocking {
        for (code in listOf(401, 403)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("{}"))
            assertEquals(SessionResult.NoAccess, session.open())
        }
        assertEquals(2, refused)
        assertTrue(stored.isEmpty())
    }

    @Test fun withoutACredentialTheServerIsNotAsked() = runBlocking {
        credential = null
        assertEquals(SessionResult.NoAccess, session.open())
        assertEquals(0, server.requestCount)
    }

    @Test fun anythingElseChangesNothingAndCanBeTriedAgain() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204)) // no cookie in it
        server.enqueue(MockResponse().setResponseCode(404)) // a server older than the endpoint
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(303).addHeader("Location", "https://outra.example/"))
        repeat(4) { assertEquals(SessionResult.Failed(WebSession.UNEXPECTED), session.open()) }
        server.shutdown()
        assertEquals(SessionResult.Failed(WebSession.NO_CONNECTION), session.open())
        assertEquals(0, refused)
        assertTrue(stored.isEmpty())
    }
}
