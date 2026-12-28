package dev.parallax.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.Socket

class ServerTest {
    private val store = Store(null)
    private val usage = Usage(store, store::settings)
    private val monid = Monid({ "secret-key-value" }, usage)
    private val ai = object : Ai { override suspend fun ask(task: Task, input: String) = JsonObject(); override suspend fun search(task: Task, input: String) = JsonObject() }
    // The engine is not started: these tests cover requests, not jobs.
    private val engine = Engine(store, Readers(monid), monid, ai, CoroutineScope(Dispatchers.Default))
    private val server = Server(store, { engine }, usage, monid, 0)
    @Before fun start() = server.start()
    @After fun stop() = server.close()

    /** Written by hand because Java's own client does not let a test choose Host or Origin. */
    private fun send(method: String, path: String, body: String? = null, host: String = "127.0.0.1:${server.port}", origin: String? = "http://127.0.0.1:${server.port}", type: String = "application/json"): Pair<Int, String> =
        Socket("127.0.0.1", server.port).use { socket ->
            val bytes = body.orEmpty().toByteArray()
            socket.getOutputStream().apply {
                write(("$method $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n" + (if (origin != null) "Origin: $origin\r\n" else "") + "Content-Type: $type\r\nContent-Length: ${bytes.size}\r\n\r\n").toByteArray()); write(bytes); flush()
            }
            val text = socket.getInputStream().readBytes().decodeToString()
            text.substringAfter(' ').substringBefore(' ').toInt() to text
        }
    private fun body(reply: String) = JsonParser.parseString(reply.substringAfter("\r\n\r\n")).asJsonObject
    private val save = """{"text":"https://example.com/story"}"""

    @Test fun `another website cannot read or change stories`() {
        assertEquals(403, send("GET", "/api/desk", host = "evil.example:${server.port}").first)
        for (origin in listOf(null, "null", "https://evil.example", "http://127.0.0.1:1", "https://127.0.0.1:${server.port}")) assertEquals(origin, 403, send("POST", "/api/save", save, origin = origin).first)
        assertEquals("a form can post plain text without asking", 415, send("POST", "/api/save", save, type = "text/plain").first)
        assertTrue(store.stories().isEmpty())
        assertEquals(200, send("POST", "/api/save", save).first)
        assertEquals(1, store.stories().size)
    }
    @Test fun `the key never reaches the page`() {
        send("POST", "/api/save", save)
        for (path in listOf("/", "/desk.js", "/api/desk", "/api/settings", "/api/story/" + store.stories().single().id)) {
            val (code, text) = send("GET", path); assertEquals(path, 200, code); assertFalse(path, "secret-key-value" in text)
        }
    }
    @Test fun `only the listed files are served`() {
        for (path in listOf("/../Main.kt", "/%2e%2e/desk.db", "/web/index.html", "/api/story/none")) assertEquals(path, 404, send("GET", path).first)
        assertTrue("Content-security-policy: default-src 'none'; script-src 'self'" in send("GET", "/").second)
    }
    @Test fun `errors say what to do`() {
        assertEquals("Paste the link to one X post. Profiles and lists can’t be saved.", body(send("POST", "/api/save", """{"text":"https://x.com/tobi"}""").second).text("error"))
        assertEquals(400, send("POST", "/api/save", "not json").first)
        for (bad in listOf("-1", "2.5", "4294967297", "\"\"", "null")) assertEquals(bad, 400, send("POST", "/api/settings", """{"searches":$bad,"aiRequests":5}""").first)
        assertEquals(400, send("POST", "/api/settings", """{"aiRequests":5}""").first)
        assertEquals(Settings(), store.settings())
        assertEquals(200, send("POST", "/api/settings", """{"searches":5}""").first)
        assertEquals(200, send("POST", "/api/settings", """{"searches":6,"aiRequests":0}""").first)
        assertEquals(Settings(6), store.settings())
    }
    @Test fun `only what the reader was shown counts as seen`() {
        val now = System.currentTimeMillis()
        store.add(Story("s", now - DAY, builtAt = now - DAY, events = listOf(Event(1, "2026-12-01", addedAt = now - 5000), Event(2, "2026-12-02", addedAt = now - 1000))), null, now)
        assertEquals(2, body(send("GET", "/api/story/s").second).number("fresh"))
        assertEquals(1, body(send("POST", "/api/story/s/seen", """{"at":${now - 3000}}""").second).number("fresh"))
        assertEquals("an older tab does not undo it", 1, body(send("POST", "/api/story/s/seen", """{"at":${now - 9000}}""").second).number("fresh"))
        assertEquals(400, send("POST", "/api/story/s/seen", "{}").first)
    }
    @Test fun `text pasted for a closed page becomes a source`() = runBlocking {
        send("POST", "/api/save", save)
        val id = store.stories().single().id
        store.change(id) { it.copy(needsText = true, problem = "Closed") }
        val reply = body(send("POST", "/api/story/$id/text", """{"text":"First sentence here. Second sentence here."}""").second)
        assertFalse(reply.get("needsText").asBoolean)
        val story = store.get(id)!!
        assertEquals(listOf("First sentence here.", "Second sentence here."), story.sources.single().sentences)
        assertEquals(Step.NAME, store.job(id)!!.step)
    }
}
