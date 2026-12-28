package dev.parallax.desk

import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Manual diagnostics. Only the usage ledger is shared with probe and serve. */
internal suspend fun phaseZero(args: List<String>, ledger: Store) {
    val usage = Usage(ledger, ledger::settings)
    fun report() {
        val now = System.currentTimeMillis()
        for (bucket in listOf(Usage.AI, Usage.SEARCH, Usage.PAGES, Usage.SOCIAL)) {
            val totals = listOf(60_000L, 3_600_000L, DAY).map { ledger.count(bucket, now - it) }
            println("$bucket minute/hour/day=" + totals.joinToString("/"))
        }
        println("Daily limits: ${ledger.settings()}")
    }
    report()
    when (args) {
        listOf("usage"), listOf("snapshot") -> return
        listOf("check") -> {
            check(System.getenv("PARALLAX_CODEX_SERIAL") == "1")
            check(System.getProperty("user.name") != "root")
            check(ProcessBuilder("codex", "--version").inheritIO().start().waitFor() == 0)
            val file = dataFolder.resolve("check.db")
            Store(file).use { it.save(Settings(17, 23)) }
            Store(file).use { check(it.settings() == Settings(17, 23)) }
            println("PASS non-root, SQLite write/reopen, Codex executable and serial mode")
            return
        }
    }
    if (args.size == 2 && args.first() == "read") {
        val links = inputs(args[1])
        require(links.size == 10 && links.distinctBy { it.key }.size == 10 && links.all { it.site == Site.ARTICLE }) {
            "Provide ten distinct public article links."
        }
        // Deliberately disable remote rendering and all account calls for this preflight.
        val readers = Readers(Monid({ null }, usage))
        var opened = 0
        for ((i, link) in links.withIndex()) {
            val start = System.nanoTime()
            val result = try {
                if (readers.open(link).seed.sentences.isNotEmpty()) { opened++; "opened" } else "empty"
            } catch (e: java.io.IOException) {
                e.javaClass.simpleName
            }
            println("article=${i + 1} result=$result elapsed_ms=" + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
        }
        println("Direct article reads: $opened/10. No search, rendering or timeline measured.")
        return
    }
    try {
        val monid = Monid({ Monid.keyFrom(keyFile) }, usage)
        if (args == listOf("search")) {
            checkMonidSearch(monid)
            return
        }
        require(System.getenv("PARALLAX_CODEX_SERIAL") == "1") { "Enable serial Codex access first." }
        val diagnostic = args == listOf("ai") || args == listOf("web")
        val ai = Codex(usage, requireSearchEvent = diagnostic) { task, delayMs -> println("CLI task=${task.name} queue_ms=$delayMs") }
        if (diagnostic) {
            if (args.single() == "ai") {
                check(readTopic(ai.ask(Tasks.name, "<data>NASA launched Artemis I on 16 November 2022.</data>")) != null)
                println("PASS structured answer")
            }
            check(ai.search(Tasks.extend, "Find NASA's launch announcement for Artemis I in 2022.")
                .objects("pages").any { readableResult(it.text("url")) != null }) { "Codex returned no usable page." }
            println("PASS Codex web search")
        } else {
            require(args.size == 3 && args[0] == "load" && args[2].matches(Regex("[a-zA-Z0-9_-]{1,48}"))) {
                "Use phase0 load LINKS RUN_NAME"
            }
            val links = inputs(args[1]).take(4)
            require(links.distinctBy { it.key }.size == 4) { "Supply four distinct links." }
            check(monid.available) { "Mount retrieval.env before the load test." }
            Store(dataFolder.resolve("load-${args[2]}.db")).use { loadStories(it, links, monid, ai) }
        }
    } finally {
        report()
    }
}

internal suspend fun checkMonidSearch(monid: Monid) {
    check(monid.available) { "Mount retrieval.env before the Monid check." }
    val hits = monid.search("NASA Artemis I launch November 2022", Topic(), news = false)
    check(hits.any { readableResult(it.url) != null }) { "Monid returned no usable page." }
    println("PASS Monid search")
}

private fun inputs(file: String) = Files.readAllLines(Path.of(file)).map(String::trim)
    .filter { it.isNotEmpty() && !it.startsWith("#") }.map(::parseLink)

// Persist the six inputs before the engine starts. Reuse a run name only to resume an interrupted run.
internal suspend fun loadStories(store: Store, links: List<Link>, monid: Monid, ai: Ai, readers: Readers = Readers(monid)) = coroutineScope {
    val now = System.currentTimeMillis()
    val ids = links.mapIndexed { i, link ->
        val id = "load$i"
        val story = Story(id, now, Seed(link.site, link.url), following = false)
        check(store.add(story, link.key, now).first.id == id) { "Use the original links in the same order." }
        id
    }
    // The urgent requests need material immediately, even before the first link has opened.
    val fixture = "questions"
    if (store.get(fixture) == null) {
        val source = Source(1, "https://example.com/transit", "Transit vote", "example", sentences =
            listOf("The council approved a tram on Monday.", "The line will open in May."), state = SourceState.READ)
        store.add(Story(fixture, now, sources = listOf(source), builtAt = now, following = false, nextId = 4,
            asked = listOf(Question(2, "What did the council approve?", now), Question(3, "When will it open?", now))), null, now)
    }
    store.dropJob(fixture)
    val engine = Engine(store, readers, monid, ai, this)
    val started = System.nanoTime()
    val finished = mutableSetOf<String>()
    fun done(key: String) {
        if (finished.add(key)) println("finished=$key elapsed_ms=" + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
    }
    val loop = engine.start()
    try {
        withTimeout(30 * 60_000L) {
            while (finished.size < 6) {
                for (id in ids) {
                    val story = checkNotNull(store.get(id))
                    check(!story.needsText && story.problem.isEmpty()) { "$id failed at ${store.job(id)?.step}" }
                    if (story.builtAt > 0 && store.job(id) == null) done(id)
                }
                for (question in checkNotNull(store.get(fixture)).asked) {
                    check(question.problem.isEmpty()) { "Question ${question.id} failed" }
                    if (!question.waiting) {
                        check(question.points.isNotEmpty()) { "Question ${question.id} returned no supported answer." }
                        done("question-${question.id}")
                    }
                }
                delay(200)
            }
        }
        check(store.stories().size == 5 && store.get(fixture)!!.asked.size == 2)
        println("PASS four stories and two urgent questions")
    } finally {
        loop.cancelAndJoin()
    }
}
