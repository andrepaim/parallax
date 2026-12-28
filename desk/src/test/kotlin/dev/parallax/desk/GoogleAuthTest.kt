package dev.parallax.desk

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class GoogleAuthTest {
    @get:Rule val dir = TemporaryFolder()
    private val origin = "https://desk.example"
    private val owner = "reader@gmail.com"
    private var time = 1000L
    private var nonce = ""
    private var challenge = ""
    private var email = owner
    private var verified = true
    private val exchanges = AtomicInteger()
    private val provider = ExchangeCode { code, verifier ->
        exchanges.incrementAndGet()
        assertEquals("test+code", code)
        assertEquals(challenge, Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
        Identity(email, verified, "subject", nonce)
    }
    private val auth = GoogleAuth(origin, owner, "client", provider) { time }

    private fun parseStart(location: String): String {
        val url = location.toHttpUrl()
        assertEquals("accounts.google.com", url.host)
        assertEquals("openid email", url.queryParameter("scope"))
        assertEquals(origin + CALLBACK, url.queryParameter("redirect_uri"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertFalse(location.contains("reader"))
        nonce = url.queryParameter("nonce")!!
        challenge = url.queryParameter("code_challenge")!!
        return url.queryParameter("state")!!
    }
    private fun start() = parseStart(auth.start().toString())
    private fun finish(state: String) = auth.finish(state, state, "test+code")

    @Test fun `a verified owner has a session but aliases other users and unverified addresses do not`() {
        for (value in listOf("other@gmail.com", "reader+alias@gmail.com", "rea.der@gmail.com", "reader@gmail.com.example", "")) {
            email = value
            assertNull(finish(start()))
        }
        email = owner
        verified = false
        assertNull(finish(start()))
        verified = true
        val bad = start()
        nonce = "mismatch"
        assertNull(finish(bad))
        val token = finish(start())!!
        assertTrue(auth.valid(token))
        assertFalse(auth.valid("invalid"))
        time += SESSION_SECONDS * 1000L
        assertFalse(auth.valid(token))
    }

    @Test fun `state is browser bound short lived and single use`() {
        val state = start()
        assertNull(auth.finish(null, state, "test+code"))
        assertNull(auth.finish("different", state, "test+code"))
        assertNotNull(finish(state))
        assertNull(finish(state))
        val expired = start()
        time += STATE_SECONDS * 1000L
        assertNull(finish(expired))
        assertEquals(1, exchanges.get())
    }

    @Test fun `public startup requires an HTTPS origin one owner and the matching Google web client`() {
        val config = dir.root.toPath()
        val env = mapOf("PARALLAX_BIND" to "0.0.0.0", "PARALLAX_ORIGIN" to origin)
        assertNull(WebAccess.load(config, emptyMap()).google)
        assertThrows(IllegalArgumentException::class.java) { WebAccess.load(config, env - "PARALLAX_ORIGIN") }
        for (url in listOf("http://desk.example", "$origin/", "$origin/path", "https://a@desk.example", "$origin?foo")) {
            assertThrows(IllegalArgumentException::class.java) { GoogleAuth(url, owner, "client", provider) }
        }
        val google = dir.newFolder("google")
        val file = google.resolve("owner-email")
        file.writeText(owner)
        assertThrows(IllegalStateException::class.java) { WebAccess.load(config, env) }
        val client = google.resolve("client.json")
        val json = """{"web":{"client_id":"id.apps.googleusercontent.com","client_secret":"fixture","redirect_uris":["$origin$CALLBACK"]}}"""
        client.writeText(json.replace(CALLBACK,"/wrong"))
        assertThrows(IllegalArgumentException::class.java) { WebAccess.load(config, env) }
        client.writeText(json)
        for (value in listOf("*@gmail.com", "", "$owner\nother@gmail.com")) {
            file.writeText(value)
            assertThrows(IllegalArgumentException::class.java) { WebAccess.load(config, env) }
        }
        file.writeText(owner)
        assertNotNull(WebAccess.load(config, env).google)
    }

    @Test fun `the token endpoint cannot redirect credentials or substitute an email for a signed ID token`() {
        MockWebServer().use { server ->
            val exchange = GoogleExchange("client", "secret", origin + CALLBACK, server.url("/token"))
            server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/other")))
            server.enqueue(MockResponse().setBody("""{"email":"$owner","email_verified":true}"""))
            assertNull(exchange.exchange("code", "verifier"))
            assertEquals(1, server.requestCount)
            assertNull(exchange.exchange("code", "verifier"))
            val request = server.takeRequest()
            assertEquals("/token", request.path)
            assertTrue("code_verifier=verifier" in request.body.readUtf8())
        }
    }

    @Test fun `all data and events require a session and logout revokes it`() {
        Store(null).use { store ->
            val usage = Usage(store, store::settings)
            Server(store, { error("No engine needed") }, usage, Monid({ null }, usage), 0, WebAccess(google = auth)).use { server ->
                server.start()
                fun send(path: String, cookie: String = "", post: Boolean = false, source: String? = null, host: String = "desk.example"): String =
                    Socket("127.0.0.1", server.port).use { socket ->
                        socket.soTimeout = 2500
                        val request = buildString {
                            append("${if (post) "POST" else "GET"} $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n")
                            append("X-Forwarded-Email: $owner\r\nAuthorization: Bearer forged\r\n")
                            if (cookie.isNotEmpty()) append("Cookie: $cookie\r\n")
                            if (source != null) append("Origin: $source\r\n")
                            if (post) append("Content-Type: application/json\r\nContent-Length: 2\r\n\r\n{}") else append("\r\n")
                        }
                        socket.getOutputStream().write(request.toByteArray())
                        socket.getInputStream().readBytes().decodeToString()
                    }
                fun status(reply: String) = reply.substringAfter(' ').take(3).toInt()
                fun header(reply: String, name: String) = reply.lineSequence().first { it.startsWith(name, true) }.substringAfter(": ")
                for (path in listOf("/api/events", "/api/settings", "/api/desk", "/api/story/1", "/api/v1/future")) {
                    assertEquals(path, 401, status(send(path)))
                }
                assertEquals(401, status(send("/api/save", post = true, source = origin)))
                assertEquals(403, status(send(LOGIN, host = "evil.example")))
                assertEquals(200, status(send("/sign-in.html")))
                val started = send(LOGIN)
                val state = parseStart(header(started, "Location:"))
                val stateCookie = header(started, "Set-Cookie:")
                assertTrue("SameSite=Lax" in stateCookie)
                val callback = "$CALLBACK?state=$state&code=test%2Bcode"
                assertEquals("/sign-in.html#denied", header(send(callback), "Location:"))
                val reply = send(callback, stateCookie.substringBefore(';'))
                assertEquals(303, status(reply))
                assertEquals("/", header(reply, "Location:"))
                val session = header(reply, "Set-cookie: __Host-parallax=")
                for (flag in listOf("Path=/", "Secure", "HttpOnly", "SameSite=Strict")) assertTrue(flag in session)
                val cookie = session.substringBefore(';')
                assertFalse(reply.substringAfter("\r\n\r\n").contains(cookie.substringAfter('=')))
                assertEquals(200, status(send("/api/settings", cookie)))
                assertEquals(403, status(send("/api/settings", cookie, source = "https://evil.example")))
                assertEquals(403, status(send(LOGOUT, cookie, post = true)))
                assertEquals(403, status(send(LOGOUT, cookie, true, "https://evil.example")))
                assertEquals(200, status(send(LOGOUT, cookie, true, origin)))
                assertEquals(401, status(send("/api/settings", cookie)))
            }
        }
    }
}
