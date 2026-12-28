package dev.parallax.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.*
import kotlin.coroutines.ContinuationInterceptor
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

/** The whole pipeline against a local stand-in for Monid and Hacker News. No request leaves the machine. */
class EngineTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private var time = java.time.Instant.parse("2026-12-26T12:00:00Z").toEpochMilli()
    private var searchResults = "[]"
    private var charge = 0
    private var upstream = 200
    private val runs = mutableListOf<String>()

    private inner class Replies : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            if (path.startsWith("/hn/items/7")) return MockResponse().setBody("""{"id":7,"title":"Quarry changes its licence","author":"tom","created_at":"2026-12-09T10:00:00Z","url":"",
                "children":[{"id":8,"author":"ann","text":"I think this is <i>unfair</i> to us.","created_at":"2026-12-09T11:00:00Z","children":[]}]}""")
            if (path.startsWith("/hn/items/404")) return MockResponse().setResponseCode(404)
            if (path.startsWith("/hn/search")) return MockResponse().setBody("""{"hits":[]}""")
            val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
            if (path == "/v1/inspect") return MockResponse().setBody("""{"price":{"type":"PER_CALL","amount":{"value":0,"currency":"USD"}}}""")
            synchronized(runs) { runs.add(body.text("endpoint")) }
            val output = if (body.text("endpoint") == "/free/search") """{"results":$searchResults}""" else """{"posts":[]}"""
            return MockResponse().setBody("""{"cost":{"value":$charge,"currency":"USD"},"status":"COMPLETED","providerResponse":{"httpStatus":$upstream},"output":$output}""")
        }
    }
    @Before fun start() { server.dispatcher = Replies(); server.start() }
    @After fun stop() = server.shutdown()

    private class FakeAi(val fail: (String) -> Boolean = { false }) : Ai {
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        override suspend fun search(task: Task, input: String) = ask(task, input)
        override suspend fun ask(task: Task, input: String): JsonObject {
            asked.add(task.name)
            if (fail(task.name)) throw AiFailed("The AI did not finish its answer.")
            return JsonParser.parseString(when (task.name) {
                "name" -> """{"name":"Quarry licence change","language":"en","searchLanguage":"en","country":"US","queries":["quarry licence"],"names":["Quarry"],"discussion":"quarry licence"}"""
                "answer" -> if (input.endsWith("When will it open?"))
                    """{"points":[{"text":"In May.","refs":["1.1"]}]}"""
                else """{"points":[{"text":"A tram.","refs":["1.0"]}]}"""
                "comments" -> """{"question":"Fair?","positions":[]}"""
                else -> """{"pages":[]}"""
            }).asJsonObject
        }
    }
    private fun engine(store: Store, ai: Ai, scope: CoroutineScope): Engine {
        val usage = Usage(store, store::settings) { time }
        val monid = Monid({ "test-key" }, usage, server.url("/v1/"))
        return Engine(store, Readers(monid, server.url("/hn/"), okhttp3.OkHttpClient()) { time }, monid, ai, scope, { time })
    }
    @get:Rule val limit: org.junit.rules.Timeout = org.junit.rules.Timeout.seconds(30)
    private suspend fun until(check: () -> Boolean) = withTimeout(10_000) { while (!check()) delay(20) }

    // The parent owns the HTTP fixtures and kills this process during the second urgent call.
    // All story state and usage must survive without finally blocks, shutdown hooks or Store.close().
    object LoadWorker {
        @JvmStatic fun main(args: Array<String>) = runBlocking {
            val directory = Path.of(args[0])
            val base = args[1].toHttpUrl()
            val links = (70..73).map { parseLink("https://news.ycombinator.com/item?id=$it") }
            Store(directory.resolve("ledger.db")).use { ledger ->
                val usage = Usage(ledger, ledger::settings)
                val monid = Monid({ "test-key" }, usage, base.resolve("/v1/")!!)
                val ai = FakeAi { task ->
                    usage.take(Usage.AI)
                    if (task == "answer") ledger.add("answer attempts", System.currentTimeMillis())
                    if (task == "answer" && args[2] == "interrupt" && ledger.count("answer attempts", 0) == 2) {
                        Files.createFile(directory.resolve("in-flight"))
                        java.lang.Thread.sleep(30_000)
                    }
                    false
                }
                Store(directory.resolve("load.db")).use { store ->
                    loadStories(store, links, monid, ai, Readers(monid, base.resolve("/hn/")!!, okhttp3.OkHttpClient()))
                }
            }
        }
    }

    @Test fun `a killed load worker retains the first answer and counts the interrupted attempt`() = runBlocking {
        val directory = folder.root.toPath()
        val classpath = System.getProperty("desk.test.classpath", System.getProperty("java.class.path"))
        fun worker(mode: String) = ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classpath, LoadWorker::class.java.name, directory.toString(), server.url("/").toString(), mode)
            .inheritIO().start()
        fun calls(bucket: String = Usage.AI) = Store(directory.resolve("ledger.db")).use { it.count(bucket, 0) }
        fun answers() = Store(directory.resolve("load.db")).use { it.get("questions")!!.asked }
        val first = worker("interrupt")
        try {
            until { Files.exists(directory.resolve("in-flight")) || !first.isAlive }
            assertTrue(first.isAlive)
        } finally {
            first.destroyForcibly()
            check(first.waitFor(5, TimeUnit.SECONDS))
        }
        assertNotEquals(0, first.exitValue())
        val committed = answers().single { !it.waiting }
        assertEquals(2, answers().size)
        assertEquals(2, calls("answer attempts"))
        fun resume() {
            val process = worker("resume")
            try {
                assertTrue(process.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, process.exitValue())
            } finally { if (process.isAlive) process.destroyForcibly().waitFor() }
        }
        resume()
        val completed = answers()
        assertEquals(committed, completed.single { it.id == committed.id })
        assertEquals(2, completed.count { it.points.size == 1 && !it.waiting })
        val total = calls()
        assertEquals(3, calls("answer attempts"))
        val requests = server.requestCount
        resume()
        assertEquals(total, calls())
        assertEquals(requests, server.requestCount)
        assertEquals(completed, answers())
    }

    @Test fun `phase zero resumes four stories and two urgent questions without resubmission`() = runBlocking {
        val file = folder.root.toPath().resolve("load.db")
        val links = (70..73).map { parseLink("https://news.ycombinator.com/item?id=$it") }
        val ai = FakeAi()
        suspend fun runLoad(store: Store) {
            val monid = Monid({ "test-key" }, Usage(store, store::settings), server.url("/v1/"))
            loadStories(store, links, monid, ai, Readers(monid, server.url("/hn/"), okhttp3.OkHttpClient()))
        }
        Store(file).use { store ->
            val interrupted = launch { runLoad(store) }
            until { store.stories().size == 5 }
            interrupted.cancelAndJoin()
        }
        Store(file).use { store ->
            runLoad(store)
            assertEquals(4, store.stories().count { it.topic != null && it.builtAt > 0 })
            assertEquals(2, store.get("questions")!!.asked.count { !it.waiting })
            val calls = ai.asked.toList()
            runLoad(store)
            assertEquals(calls, ai.asked.toList())
        }
    }

    @Test fun `a story is built, scheduled and saved once`() = runBlocking {
        val store = Store(null); val ai = FakeAi(); val engine = engine(store, ai, this)
        val loop = engine.start()
        val id = engine.save("https://news.ycombinator.com/item?id=7").single().first.id
        until { store.get(id)!!.builtAt > 0 && !engine.busy(id) }
        val story = store.get(id)!!
        assertEquals("Quarry licence change", story.topic!!.name)
        assertEquals("I think this is unfair to us.", story.threads.single().comments.single().text)
        assertEquals(listOf("name", "comments", "extend"), ai.asked.toList())
        assertEquals(Job(id, Step.SEARCH, time + 6 * 3_600_000L), store.job(id))
        val (again, isNew) = engine.save("news.ycombinator.com/item?id=7").single()
        assertEquals(id, again.id); assertFalse(isNew)
        loop.cancelAndJoin()
    }

    @Test fun `a restart continues from the unfinished step`() = runBlocking {
        val file = folder.root.toPath().resolve("desk.db")
        var store = Store(file); var engine = engine(store, FakeAi { it == "name" }, this); var loop = engine.start()
        val id = engine.save("https://news.ycombinator.com/item?id=7").single().first.id
        until { store.job(id)?.attempts == 1 }
        assertEquals(Step.NAME, store.job(id)!!.step)
        assertEquals("The AI did not finish its answer.", store.get(id)!!.problem)
        loop.cancelAndJoin(); store.close()
        val before = server.requestCount
        time += 60_000
        store = Store(file); engine = engine(store, FakeAi(), this); loop = engine.start()
        until { store.get(id)!!.builtAt > 0 }
        assertEquals("the post was not read again", 0, (0 until server.requestCount).count { server.takeRequest().path!!.startsWith("/hn/items") && it >= before })
        assertEquals("", store.get(id)!!.problem)
        loop.cancelAndJoin(); store.close()
    }

    @Test fun `Monid diagnostic requires a usable result and only charges the search ledger`() = runBlocking {
        Store(null).use { store ->
            val usage = Usage(store, store::settings)
            val monid = Monid({ "test-key" }, usage, server.url("/v1/"))
            assertTrue(runCatching { checkMonidSearch(monid) }.exceptionOrNull() is IllegalStateException)
            searchResults = """[{"url":"https://127.0.0.1/private"}]"""
            assertTrue(runCatching { checkMonidSearch(monid) }.exceptionOrNull() is IllegalStateException)
            searchResults = """[{"url":"https://www.nasa.gov/launch"}]"""
            checkMonidSearch(monid)
            assertEquals(List(3) { "/free/search" }, runs)
            assertEquals(3, usage.today(Usage.SEARCH))
            assertEquals(0, usage.today(Usage.AI))
        }
    }

    @Test fun `a charge stops every later call`() = runBlocking {
        charge = 1
        val store = Store(null); val usage = Usage(store, store::settings) { time }
        val monid = Monid({ "test-key" }, usage, server.url("/v1/"))
        repeat(2) { assertTrue(runCatching { monid.search("a", Topic(), true) }.isFailure) }
        assertEquals(1, runs.size); assertFalse(monid.available)
    }

    @Test fun `a failure behind Monid is not an empty result`() = runBlocking {
        val store = Store(null); val usage = Usage(store, store::settings) { time }
        val monid = Monid({ "test-key" }, usage, server.url("/v1/"))
        assertTrue(monid.search("a", Topic(), true).isEmpty())
        upstream = 429; assertTrue(runCatching { monid.search("a", Topic(), true) }.exceptionOrNull() is LimitReached)
        upstream = 502; assertTrue(runCatching { monid.search("a", Topic(), true) }.exceptionOrNull() is java.io.IOException)
        upstream = 403; assertFalse("a refused search is not a missing post", runCatching { monid.search("a", Topic(), true) }.exceptionOrNull() is NotFound)
        upstream = 404; assertTrue(runCatching { monid.redditPost("a") }.exceptionOrNull() is NotFound)
        upstream = 200; assertTrue("a reply without its list", runCatching { monid.redditComments("a") }.isFailure)
        assertTrue(monid.available)
    }

    @Test fun `a silent AI process is stopped in time`() = runBlocking {
        val script = folder.newFile("codex"); script.writeText("#!/bin/sh\nexec sleep 20\n"); script.setExecutable(true)
        val store = Store(null); val start = System.nanoTime()
        val codex = Codex(Usage(store, store::settings), script.path, timeoutMs = 200)
        assertEquals("The AI took too long to answer.", runCatching { codex.ask(Tasks.name, "x") }.exceptionOrNull()?.message)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
    }

    @Test fun `a failed web search is tried again and slow pages are still read`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi { it == "extend" }, this); val loop = engine.start()
        val seed = Seed(Site.TEXT, sentences = listOf("Quarry changed its licence."))
        store.add(Story("s", time, seed, Topic("Quarry", queries = listOf("quarry")), sources = listOf(Source(1, "http://127.0.0.1/a", publisher = "a.com")), nextId = 2), null, time)
        store.schedule(Job("s", Step.EXTEND, time)); engine.refresh("s")
        until { store.get("s")!!.builtAt > 0 }
        assertEquals(0L, store.get("s")!!.searchedWebAt)
        assertNotEquals(SourceState.WAITING, store.get("s")!!.source(1)!!.state)
        loop.cancelAndJoin()
    }

    @Test fun `pasting cannot replace a text that is already quoted`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi(), this)
        store.add(Story("s", time, sources = listOf(page(1, "a.com", "", "One."), Source(2, "https://b.com/2", state = SourceState.LIMITED))), null, time)
        assertTrue(runCatching { engine.paste("s", 1, "Something else entirely.") }.isFailure)
        assertTrue(runCatching { engine.paste("s", null, "Something else entirely.") }.isFailure)
        assertEquals(listOf("One."), store.get("s")!!.source(1)!!.sentences)
        engine.paste("s", 2, "The text of the closed page."); assertEquals(SourceState.READ, store.get("s")!!.source(2)!!.state)
    }

    @Test fun `pages held back by a limit are read when it allows`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi(), this); val loop = engine.start()
        store.add(Story("s", time, Seed(Site.TEXT, sentences = listOf("Text.")), Topic("Quarry"), sources = listOf(Source(1, "https://a.com/1")), following = false, pagesAt = time + 60_000), null, time)
        store.schedule(Job("s", Step.DONE, time)); engine.restore("s")
        until { store.job("s")?.step == Step.READ_MORE }
        assertEquals(time + 60_000, store.job("s")!!.runAt)
        loop.cancelAndJoin()
    }

    @Test fun `a read-only usage snapshot sees committed WAL entries without disturbing the running desk`() {
        val file = folder.root.toPath().resolve("desk.db")
        assertThrows(IllegalArgumentException::class.java) { Store(file, readOnly = true) }
        assertFalse(Files.exists(file))
        Store(file).use { writer ->
            writer.save(Settings(11))
            writer.add(Usage.AI, time)
            Store(file, readOnly = true).use { snapshot ->
                assertEquals(Settings(11), snapshot.settings())
                writer.add(Usage.AI, time + 1)
                assertEquals(1, snapshot.count(Usage.AI, 0))
                assertThrows(java.sql.SQLException::class.java) { snapshot.add(Usage.AI, time) }
            }
            assertEquals(2, writer.count(Usage.AI, 0))
        }
    }

    @Test fun `limits stop before the call and say when to continue`() {
        val store = Store(null); val usage = Usage(store, store::settings) { time }
        repeat(205) { usage.take(Usage.AI) }
        assertEquals(205, usage.today(Usage.AI))
        repeat(45) { usage.take(Usage.SOCIAL) }
        val error = assertThrows(LimitReached::class.java) { usage.take(Usage.SOCIAL) }
        assertEquals(time + 3_600_000, error.retryAt)
        time += 3_600_001; usage.take(Usage.SOCIAL)
    }

    @Test fun `a missing thread asks for its text`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi(), this); val loop = engine.start()
        val id = engine.save("https://news.ycombinator.com/item?id=404").single().first.id
        until { store.get(id)!!.needsText }
        assertNull(store.job(id)); loop.cancelAndJoin()
    }

    @Test fun `a story deleted before its work began runs again after an undo`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi(), this); val loop = engine.start()
        val id = engine.save("https://news.ycombinator.com/item?id=7").single().first.id
        yield(); engine.delete(id); assertFalse(engine.busy(id)); engine.restore(id)
        until { store.get(id)!!.builtAt > 0 }
        loop.cancelAndJoin()
    }

    @Test fun `delete can be undone and an undone link can be saved again`() = runBlocking {
        val store = Store(null); val engine = engine(store, FakeAi(), this)
        val id = engine.save("https://example.com/a").single().first.id
        engine.delete(id); assertTrue(store.stories().isEmpty()); assertNull(store.job(id))
        engine.restore(id); assertEquals(Step.OPEN, store.job(id)!!.step)
        store.schedule(Job(id, Step.POSITIONS, time + 5)); engine.delete(id); engine.restore(id)
        assertEquals("an undo continues at the same step", Job(id, Step.POSITIONS, time + 5), store.job(id))
        store.dropJob(id); engine.delete(id); engine.restore(id); assertNull("a story that is not followed stays quiet", store.job(id))
        engine.delete(id)
        assertTrue(engine.save("https://example.com/a").single().second)
    }

    @Test fun `checks slow down when a story goes quiet`() {
        val story = Story(savedAt = time)
        assertEquals(6 * 3_600_000L, nextCheck(story, time) - time)
        assertEquals(DAY, nextCheck(story, time + 4 * DAY) - time - 4 * DAY)
        assertEquals(7 * DAY, nextCheck(story, time + 15 * DAY) - time - 15 * DAY)
        assertEquals(DAY, nextCheck(story.copy(newsAt = time + 10 * DAY), time + 15 * DAY) - time - 15 * DAY)
    }

    @Test fun `copies are listed without adding a voice`() {
        val text = (1..12).map { "Sentence number $it says something quite specific about the licence of Quarry." }.toTypedArray()
        val story = Story("s", sources = listOf(page(1, "a.com", "", *text), Source(2, "https://b.com/2", publisher = "b.com")))
        val copy = story.withPage(page(2, "b.com", "", *text)).source(2)!!
        assertEquals(SourceState.COPY, copy.state); assertEquals(1, copy.copyOf); assertTrue(copy.sentences.isEmpty())
        val failed = Story("s", sources = listOf(Source(1, "https://b.com/2", state = SourceState.FAILED), Source(2, "https://b.com/2?x=1", publisher = "b.com")))
        assertEquals("a page that failed does not hide a readable one", SourceState.READ, failed.withPage(page(2, "b.com", "", *text).copy(url = "https://b.com/2")).source(2)!!.state)
    }

    @Test fun `a question is answered, survives a restart, and keeps its answer when asking again fails`() = runBlocking {
        val file = folder.root.toPath().resolve("ask.db")
        var store = Store(file)
        store.add(Story("s", time, sources = listOf(page(1, "a.com", "2026-12-10", "The law passed."))), null, time); store.dropJob("s")
        val never = object : Ai { override suspend fun search(task: Task, input: String) = JsonObject(); override suspend fun ask(task: Task, input: String): JsonObject = awaitCancellation() }
        val first = CoroutineScope(Job()); engine(store, never, first).ask("s", " What  happened? ")
        assertEquals("What happened?", store.get("s")!!.asked.single().text)
        first.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin(); store.close()

        store = Store(file)
        var fail = false
        val ai = object : Ai { override suspend fun search(task: Task, input: String) = JsonObject()
            override suspend fun ask(task: Task, input: String): JsonObject { if (fail) throw AiFailed("The AI took too long to answer."); return JsonParser.parseString("""{"points":[{"text":"It passed.","refs":["1.0"]}],"missing":""}""").asJsonObject } }
        val engine = engine(store, ai, this); val loop = engine.start()
        fun question() = store.get("s")!!.asked.single()
        until { !question().waiting }
        assertEquals("It passed.", question().points.single().text)
        fail = true; engine.askAgain("s", question().id); until { !question().waiting }
        assertEquals("The AI took too long to answer.", question().problem); assertEquals(1, question().points.size)
        fail = false; engine.askAgain("s", question().id); until { !question().waiting }
        assertEquals("", question().problem)
        assertEquals("Write a question first.", runCatching { engine.ask("s", " ") }.exceptionOrNull()!!.message)
        engine.forget("s", question().id); assertTrue(store.get("s")!!.asked.isEmpty())
        loop.cancelAndJoin(); store.close()
    }
    @Test fun `quotes of an older story are judged at the start, and a failure harms nothing`() = runBlocking {
        val store = Store(null)
        val event = Event(4, "2026-12-09", title = "Law passes", refs = listOf(Ref(1, 0), Ref(1, 1)))
        store.add(Story("s", time, builtAt = time, sources = listOf(page(1, "a.com", "", "A match.", "The law passed.")), events = listOf(event), nextId = 9), null, time); store.dropJob("s")
        var broken = true; val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val ai = object : Ai { override suspend fun search(task: Task, input: String) = JsonObject()
            override suspend fun ask(task: Task, input: String): JsonObject { asked.add(task.name); if (broken) throw IllegalStateException("odd"); return JsonParser.parseString("""{"items":[{"item":1,"states":[2],"dates":[1],"passing":[]}]}""").asJsonObject } }
        var loop = engine(store, ai, this).start(); until { asked.size == 2 }; delay(100)
        assertTrue("the engine keeps running", loop.isActive); assertEquals(event, store.get("s")!!.events.single()); loop.cancelAndJoin()
        broken = false; loop = engine(store, ai, this).start()
        until { store.get("s")!!.events.single().judged.isNotEmpty() }
        assertEquals(listOf(Ref(1, 1), Ref(1, 0)), store.get("s")!!.events.single().refs); assertEquals(setOf("quotes", "relate"), asked.toSet())
        loop.cancelAndJoin()
    }

    @Test fun `a question needs something to read`() = runBlocking {
        val store = Store(null); store.add(Story("s", time), null, time)
        assertTrue(runCatching { engine(store, FakeAi(), this).ask("s", "What happened?") }.exceptionOrNull() is java.io.IOException)
        assertTrue(store.get("s")!!.asked.isEmpty())
    }

    @Test fun `deleting a story stops its questions and an undo asks them again`() = runBlocking {
        val store = Store(null); var asked = 0; var stopped = 0
        store.add(Story("s", time, sources = listOf(page(1, "a.com", "2026-12-10", "The law passed."))), null, time); store.dropJob("s")
        val ai = object : Ai { override suspend fun search(task: Task, input: String) = JsonObject()
            override suspend fun ask(task: Task, input: String): JsonObject { asked++; try { awaitCancellation() } finally { stopped++ } } }
        val scope = CoroutineScope(Job() + coroutineContext[ContinuationInterceptor]!!); val engine = engine(store, ai, scope)
        repeat(3) { engine.ask("s", "Question $it?") }; until { asked == 3 }
        assertTrue("three can wait at once", runCatching { engine.ask("s", "One more?") }.isFailure)
        engine.delete("s"); until { stopped == 3 }
        engine.restore("s"); until { asked == 6 }
        engine.forget("s", store.get("s")!!.asked.first().id); until { stopped == 4 }
        assertEquals(6, asked)
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancelAndJoin()
    }
}
