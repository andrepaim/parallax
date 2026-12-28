package dev.parallax.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AiFailed(message: String) : IOException(message)

interface Ai {
    /** Answers from [input] alone. [input] can contain text from any website, so the request can use no tools. */
    suspend fun ask(task: Task, input: String): JsonObject
    /** Searches the web. [input] must come from the topic, never from page text. */
    suspend fun search(task: Task, input: String): JsonObject
}

data class Task(val name: String, val instructions: String, val schema: String, val quick: Boolean = false, val urgent: Boolean = false)

/** The Codex CLI signed in with the reader's own ChatGPT plan, started in an empty folder for one answer. */
class Codex(private val usage: Usage, private val command: String = "codex", private val model: String = "gpt-6.3-astra",
            private val quickModel: String = "gpt-6.2-sol", private val timeoutMs: Long = 240_000,
            serial: Boolean = System.getenv("PARALLAX_CODEX_SERIAL") == "1",
            private val onStart: (Task, Long) -> Unit = { _, _ -> }) : Ai {
    @Volatile private var retryAt = 0L
    private val slots = Semaphore(if (serial) 1 else 4)
    /** In the container, both queues must share one permit while the CLI can refresh its sign-in. */
    private val urgent = if (serial) slots else Semaphore(2)

    override suspend fun ask(task: Task, input: String) = run(task, input, web = false)
    override suspend fun search(task: Task, input: String) = run(task, input, web = true)

    private fun arguments(folder: String, schema: String, task: Task, web: Boolean) = buildList {
        addAll(listOf(command, "exec", "--ephemeral", "--ignore-user-config", "--ignore-rules", "--skip-git-repo-check", "--no-subagents",
            "--sandbox", "read-only", "--web-search", if (web) "live" else "disabled", "-c", "approval_policy=\"never\"",
            "-C", folder, "--model", if (task.quick || web) quickModel else model, "--effort", "low", "--output-schema", schema, "--json"))
        for (feature in features) { add("--disable"); add(feature) }
        // Codex reaches web search through this host. Without web search it stays off and any tool call fails.
        if (!web) { add("--disable"); add("code_mode_host") }
        add("-")
    }

    private suspend fun run(task: Task, input: String, web: Boolean): JsonObject {
        val queued = System.nanoTime()
        return (if (task.urgent) urgent else slots).withPermit {
            currentCoroutineContext().ensureActive()
            val resume = retryAt
            if (resume > System.currentTimeMillis()) throw LimitReached("Codex", resume)
            onStart(task, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - queued))
            try {
                execute(task, input, web)
            } catch (error: LimitReached) {
                retryAt = error.retryAt
                throw error
            }
        }
    }

    private suspend fun execute(task: Task, input: String, web: Boolean): JsonObject {
        usage.take(Usage.AI)
        val folder = Files.createTempDirectory("parallax-ai")
        return try {
            val schema = Files.createTempFile("parallax-schema", ".json")
            try {
                Files.writeString(schema, task.schema)
                val builder = ProcessBuilder(arguments(folder.toString(), schema.toString(), task, web)).directory(folder.toFile())
                builder.environment().remove("MONID_API_KEY")
                val process = try { builder.start() } catch (_: IOException) {
                    throw AiFailed("The Codex CLI could not start. Install it and run “codex login”.")
                }
                // Drain all three pipes independently. Only the wait is cancellable.
                // A signed-out CLI can exit before any JSON. Never echo its diagnostics or treat them as answers.
                val diagnostics = CompletableDeferred<Pair<Boolean, Boolean>>()
                thread(isDaemon = true) {
                    diagnostics.complete(runCatching {
                        process.errorStream.bufferedReader().useLines { lines ->
                            lines.fold(false to false) { (login, limited), line ->
                                (login || line.startsWith("Error: Not logged in.")) to (limited || rateLimit.containsMatchIn(line))
                            }
                        }
                    }.getOrDefault(false to false))
                }
                // Killing the process then ends the threads.
                val output = CompletableDeferred<List<String>>()
                thread(isDaemon = true) { runCatching { process.outputStream.bufferedWriter().use { it.write(task.instructions + "\n\n" + input) } } }
                thread(isDaemon = true) { output.complete(runCatching { process.inputStream.bufferedReader().readLines() }.getOrDefault(emptyList())) }
                val (lines, errors) = try {
                    withTimeout(timeoutMs) { output.await() to diagnostics.await() }
                } catch (_: TimeoutCancellationException) {
                    throw AiFailed("The AI took too long to answer.")
                } finally {
                    process.descendants().forEach { it.destroyForcibly() }
                    process.destroyForcibly().waitFor()
                }
                parseCodex(lines, web, errors.first, errors.second)
            } finally { Files.deleteIfExists(schema) }
        } finally { folder.toFile().deleteRecursively() }
    }

    companion object {
        private val features = listOf("shell_tool", "unified_exec", "apps", "plugins", "browser_use", "browser_use_external", "computer_use",
            "in_app_browser", "image_generation", "view_image", "multi_agent", "hooks", "goals", "sleep_tool", "tool_suggest",
            "skill_mcp_dependency_install", "workspace_dependencies")
    }
}

private val rateLimit = Regex("""usage[ _-]limit|rate[ _-]limit|\b429\b""", RegexOption.IGNORE_CASE)
private val answerItems = setOf("agent_message", "reasoning", "error")
private val searchItems = answerItems + setOf("web_search", "tool_call")

/** An answer counts only if Codex finished and used no tool beyond what the request allowed. */
internal fun parseCodex(lines: List<String>, web: Boolean, needsLogin: Boolean = false, limited: Boolean = false): JsonObject {
    var searched = false
    var answer: String? = null
    var finished = false
    var problem = ""
    for (line in lines) {
        val event = runCatching { JsonParser.parseString(line).asJsonObject }.getOrNull() ?: continue
        when (event.text("type")) {
            "item.started", "item.completed", "item.updated" -> {
                val item = event.getAsJsonObject("item") ?: continue
                val type = item.text("type")
                if (type !in (if (web) searchItems else answerItems) || type == "tool_call" && item.text("tool") !in setOf("exec", "wait"))
                    throw AiFailed("The AI tried to use a tool, so its answer was discarded.")
                if (type == "web_search" && event.text("type") == "item.completed") searched = true
                if (type == "agent_message" && event.text("type") == "item.completed") answer = item.text("text")
            }
            "turn.completed" -> finished = true
            "turn.failed", "error" -> problem = (event.getAsJsonObject("error") ?: event).text("message")
        }
    }
    if (!finished || answer == null) throw AiFailed(when {
        limited || rateLimit.containsMatchIn(problem) -> throw LimitReached("Codex", System.currentTimeMillis() + 3_600_000)
        needsLogin || "not logged in" in problem.lowercase() || "log in" in problem.lowercase() ||
            "401" in problem || "unauthorized" in problem.lowercase() -> "Codex is signed out. Sign in to Codex on the machine running Parallax, then try again."
        else -> "The AI did not finish its answer."
    })
    if (web && !searched) throw AiFailed("The CLI did not confirm a completed web search.")
    return try { JsonParser.parseString(answer).asJsonObject } catch (_: RuntimeException) { throw AiFailed("The AI returned an unreadable answer.") }
}
