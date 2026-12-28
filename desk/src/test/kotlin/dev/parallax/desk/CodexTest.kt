package dev.parallax.desk

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CodexTest {
    @get:Rule val folder = TemporaryFolder()

    // Record process lifetimes outside the CLI's working directory. Never use a real account.
    private fun fake(): File = folder.newFile("codex").apply {
        writeText("""#!/bin/sh
set -eu
cd "$(dirname "$0")"
cat >/dev/null
echo "$$" >> starts
if [ -e hold ]; then exec sleep 30; fi
if [ -e fail ]; then exit 1; fi
if [ -e limited ]; then echo 'HTTP 429 private' >&2; exit 1; fi
if [ -e signed-out ]; then
    echo 'Error: Not logged in. Run `codex login` or set CODEX_API_KEY.' >&2
    echo 'private diagnostic' >&2
    exit 1
fi
if ! mkdir active; then echo overlap >> errors; exit 1; fi
sleep 0.08
rmdir active
case " $* " in
    *" --web-search live "*) echo '{"type":"item.completed","item":{"type":"web_search"}}' ;;
esac
echo '{"type":"item.completed","item":{"type":"agent_message","text":"{}"}}'
echo '{"type":"turn.completed"}'
""")
        check(setExecutable(true))
    }

    @Test fun `signed out before JSON gives a safe message and releases the slot`() = runBlocking {
        Store(null).use { store ->
            val ai = Codex(Usage(store, store::settings), fake().path, serial = true)
            val signedOut = folder.newFile("signed-out")
            val error = runCatching { ai.ask(Tasks.name, "test") }.exceptionOrNull()
            assertTrue(error is AiFailed)
            val message = "Codex is signed out. Sign in to Codex on the machine running Parallax, then try again."
            assertEquals(message, error?.message)
            val failed = """{"type":"turn.failed","error":{"message":"Not logged in. private diagnostic"}}"""
            assertEquals(message, assertThrows(AiFailed::class.java) { parseCodex(listOf(failed), false) }.message)
            check(signedOut.delete())
            withTimeout(5000) { ai.ask(Tasks.name, "test") }
            Unit
        }
    }

    @Test fun `Codex throttling pauses both queues without charging blocked attempts`() = runBlocking {
        Store(null).use { store ->
            val usage = Usage(store, store::settings)
            val ai = Codex(usage, fake().path, serial = true)
            folder.newFile("limited")
            val first = runCatching { ai.ask(Tasks.name, "test") }.exceptionOrNull() as LimitReached
            val next = runCatching { ai.ask(Tasks.answer, "test") }.exceptionOrNull() as LimitReached
            assertEquals("Codex", first.bucket)
            assertEquals(first.retryAt, next.retryAt)
            assertEquals(1, usage.today(Usage.AI))
        }
    }

    @Test fun `web reply needs a completed search even when the answer has URLs`() {
        val answer = """{"type":"item.completed","item":{"type":"agent_message","text":"{\"pages\":[{\"url\":\"https://www.nasa.gov/launch\"}]}"}}"""
        val reply = listOf(answer, """{"type":"turn.completed"}""")
        fun verify(events: List<String>) = parseCodex(events + reply, web = true)
        assertThrows(AiFailed::class.java) { verify(emptyList()) }
        assertThrows(AiFailed::class.java) { verify(listOf("""{"type":"item.completed","item":{"type":"tool_call","tool":"exec"}}""")) }
        assertThrows(AiFailed::class.java) { verify(listOf("""{"type":"item.started","item":{"type":"web_search"}}""")) }
        assertEquals(1, verify(listOf("""{"type":"item.completed","item":{"type":"web_search"}}""")).objects("pages").size)
    }

    @Test fun `one sign-in serializes ordinary calls web search and urgent answers`() = runBlocking {
        Store(null).use { store ->
            val usage = Usage(store, store::settings)
            val ai = Codex(usage, fake().path, serial = true)
            withTimeout(10_000) {
                (0..5).map { i -> async {
                    when (i) {
                        0 -> ai.search(Tasks.extend, "test")
                        in 1..3 -> ai.ask(Tasks.name, "test")
                        else -> ai.ask(Tasks.answer, "test")
                    }
                } }.awaitAll()
            }
            assertEquals(6, usage.today(Usage.AI))
            assertEquals(6, folder.root.resolve("starts").readLines().size)
            assertFalse(folder.root.resolve("errors").exists())
        }
    }

    @Test fun `cancellation kills the owner and skips queued calls without charging`() = runBlocking {
        Store(null).use { store ->
            val usage = Usage(store, store::settings)
            val ai = Codex(usage, fake().path, serial = true)
            val hold = folder.newFile("hold")
            val starts = folder.root.resolve("starts")
            val first = launch { ai.ask(Tasks.name, "test") }
            withTimeout(5000) { while (starts.length() == 0L) delay(10) }
            val waiting = launch(start = CoroutineStart.UNDISPATCHED) { ai.ask(Tasks.answer, "test") }
            waiting.cancelAndJoin()
            assertEquals(1, usage.today(Usage.AI))
            first.cancelAndJoin()
            assertFalse(ProcessHandle.of(starts.readLines().single().toLong()).isPresent)
            check(hold.delete())
            val fail = folder.newFile("fail")
            assertTrue(runCatching { ai.search(Tasks.extend, "test") }.exceptionOrNull() is AiFailed)
            check(fail.delete())
            withTimeout(5000) { ai.ask(Tasks.answer, "test") }
            assertEquals(3, usage.today(Usage.AI))
        }
    }
}
