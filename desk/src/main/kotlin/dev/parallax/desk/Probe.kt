package dev.parallax.desk

import com.google.gson.GsonBuilder
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentHashMap

/** Step 0: runs real links one at a time and measures what the plan needs to know. Results contain other people's text, so keep them outside Git. */
suspend fun probe(links: List<String>, folder: Path, ledger: Store) = coroutineScope {
    require(!Files.exists(folder)) { "Choose a new folder for the results." }
    Files.createDirectories(folder)
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------"))
    val store = Store(folder.resolve("probe.db"))
    // The limits belong to the reader's accounts, so every run counts towards the same ones as the desk.
    val usage = Usage(ledger, ledger::settings)
    val monid = Monid({ Monid.keyFrom(keyFile) }, usage)
    val times = ConcurrentHashMap<String, MutableMap<String, Double>>()
    fun mark(id: String, name: String, since: Long) { times.getOrPut(id) { ConcurrentHashMap() }.putIfAbsent(name, (System.currentTimeMillis() - since) / 1000.0) }
    val engine = Engine(store, Readers(monid), monid, Codex(usage), this, changed = { id ->
        store.get(id)?.let { story ->
            val view = story.view(store.job(id), true)
            if (story.seed.sentences.isNotEmpty()) mark(id, "post", story.savedAt)
            if (story.topic != null) mark(id, "topic", story.savedAt)
            if (story.sources.count { it.origin == Origin.SEARCH } > 0) mark(id, "sources", story.savedAt)
            if (view.events.size >= 3) mark(id, "timeline", story.savedAt)
            if (story.events.isNotEmpty()) mark(id, "events", story.savedAt)
            if (view.positions.isNotEmpty()) mark(id, "positions", story.savedAt)
            if (story.builtAt > 0) mark(id, "done", story.savedAt)
        }
    })
    val loop = engine.start()
    val json = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    println("%-12s %5s %5s %5s %8s %6s %9s %5s | %9s %6s %4s %8s".format("site", "post", "topic", "srcs", "timeline", "events", "positions", "done", "read/found", "copies", "off", "comments"))
    // One at a time, so that every time is measured alone.
    for ((index, link) in links.flatMap { splitInput(it) ?: listOf(it) }.withIndex()) {
        val saved = try { engine.save(link).single().first } catch (error: Exception) { println("$link: ${error.message}"); continue }
        withTimeoutOrNull(420_000) {
            while (true) {
                val story = store.get(saved.id) ?: break
                if (story.builtAt > 0 || story.needsText || (store.job(saved.id)?.attempts ?: 0) >= 3) break
                delay(200)
            }
        }
        val story = store.get(saved.id) ?: continue
        Files.writeString(folder.resolve("%02d.json".format(index + 1)), json.toJson(story.view(store.job(saved.id), false)))
        val t = times[saved.id].orEmpty()
        fun at(name: String) = t[name]?.let { "%.0f".format(it) } ?: "-"
        val tried = story.sources.filter { it.origin != Origin.SAVED }
        println("%-12s %5s %5s %5s %8s %6s %9s %5s | %9s %6d %4d %8d %s".format(story.seed.site.label, at("post"), at("topic"), at("sources"), at("timeline"), at("events"), at("positions"), at("done"),
            "${tried.count { it.state !in setOf(SourceState.FAILED, SourceState.LIMITED, SourceState.WAITING) }}/${tried.size}", story.sources.count { it.state == SourceState.COPY },
            story.sources.count { it.state == SourceState.OFF_TOPIC }, story.threads.sumOf { it.comments.size }, story.problem.take(80)))
        // Stop this story, so that the next one is measured alone, but keep what it found.
        engine.delete(saved.id); store.dropJob(saved.id); store.restore(saved.id)
    }
    println("Calls today: ${usage.today(Usage.AI)} AI, ${usage.today(Usage.SEARCH)} searches, ${usage.today(Usage.PAGES)} rendered pages, ${usage.today(Usage.SOCIAL)} social")
    loop.cancelAndJoin()
    store.close()
}
