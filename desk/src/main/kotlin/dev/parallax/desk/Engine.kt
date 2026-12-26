package dev.parallax.desk

import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.PublicWeb
import dev.parallax.desk.Tasks.inLanguage
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val HOUR = 3_600_000L
private const val FIRST_PAGES_MS = 18_000L
private const val PAGES_PER_STORY = 14
private const val PAGES_PER_UPDATE = 6

/** When to look again: every six hours for three days, then daily, then weekly after two weeks without news. */
fun nextCheck(story: Story, now: Long): Long = now + when {
    now - story.savedAt < 3 * DAY -> 6 * HOUR
    now - maxOf(story.newsAt, story.savedAt) > 14 * DAY -> 7 * DAY
    else -> DAY
}

/** Runs each story's steps in the background. Every step saves its own result and then names the next one. */
class Engine(private val store: Store, private val readers: Readers, private val monid: Monid, private val ai: Ai,
             private val scope: CoroutineScope, private val clock: () -> Long = System::currentTimeMillis, private val changed: (String) -> Unit = {}) {
    private val running = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    /** Stories whose work must not start, because something the reader did is being applied. */
    private val held = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val stories = Semaphore(4)
    private val pages = Semaphore(8)
    private val sites = ConcurrentHashMap<String, Mutex>()

    fun start() = scope.launch {
        store.stories().forEach(::answerWaiting)
        // What a story lacks because a request failed, or because the story is older than this.
        launch { store.stories().filter { it.builtAt > 0 }.forEach { explain(it.id) } }
        while (isActive) {
            val now = clock()
            for (job in store.jobs()) {
                if (job.runAt > now || running.containsKey(job.story) || synchronized(held) { job.story in held }) continue
                val task = launch(start = CoroutineStart.LAZY) { stories.withPermit { work(job.story) } }
                // Not a finally block: a task cancelled before it starts never runs one.
                task.invokeOnCompletion { if (running.remove(job.story, task)) wake.trySend(Unit) }
                if (synchronized(held) { job.story !in held && running.putIfAbsent(job.story, task) == null }) task.start() else task.cancel()
            }
            val next = store.jobs().filter { !running.containsKey(it.story) }.minOfOrNull { it.runAt } ?: Long.MAX_VALUE
            // A sleeping PC stops timers, so look at the clock at least every minute.
            withTimeoutOrNull((next - clock()).coerceIn(250, 60_000)) { wake.receive() }
        }
    }

    // What the reader does

    fun save(input: String): List<Pair<Story, Boolean>> {
        val links = splitInput(input)
        return if (links == null) {
            if (input.trim().length < 40) throw IOException("Paste a link, or at least a sentence or two of text.")
            listOf(create(openText(input).seed, null))
        } else links.map(::parseLink).distinctBy { it.key }.map { create(Seed(it.site, it.url), it.key) }
    }
    private fun create(seed: Seed, link: String?): Pair<Story, Boolean> {
        val now = clock()
        return store.add(Story(UUID.randomUUID().toString().take(8), now, seed), link, now).also { nudge(it.first.id) }
    }

    /** Text the reader copied from a page that Parallax could not open: either the saved post or one of the sources. */
    suspend fun paste(id: String, source: Int?, text: String) {
        val opened = openText(text)
        val story = store.get(id) ?: return
        // Quotes point at stored sentences. Replacing a text that was already used would change what people are shown to have said.
        val missing = if (source == null) story.needsText else story.source(source)?.state in setOf(SourceState.LIMITED, SourceState.FAILED)
        if (!missing) throw IOException("Parallax already has the text of this page.")
        stopped(id) { store.change(id, Job(id, if (source == null) Step.NAME else Step.GROUP, clock())) { story ->
            if (source == null) {
                val seed = story.seed.copy(title = story.seed.title.ifEmpty { opened.seed.title }, sentences = opened.seed.sentences, pasted = true)
                val own = if (seed.site.social || seed.site == Site.TEXT) null else Source(story.nextId, seed.url, seed.title,
                    runCatching { PublicWeb.publisher(seed.url) }.getOrDefault(""), "", seed.sentences, Origin.PASTED, SourceState.READ, addedAt = clock())
                story.copy(seed = seed, needsText = false, problem = "", sources = story.sources + listOfNotNull(own), nextId = story.nextId + 1)
            } else {
                // The same check as for a page Parallax read itself, because a locked page can repeat a report that is already here.
                val pasted = story.source(source)!!.copy(sentences = opened.seed.sentences, state = SourceState.READ, origin = Origin.PASTED, reason = "", addedAt = clock(), grouped = false, placed = false)
                story.copy(sources = story.sources.map { if (it.id == source) it.copy(state = SourceState.WAITING) else it }).withPage(pasted)
            }
        } }
        nudge(id)
    }
    fun refresh(id: String) {
        if (running.containsKey(id)) return
        val story = store.get(id) ?: return
        val job = store.job(id)
        // An unfinished build continues from its own step; a finished one starts a new check.
        val step = job?.step?.takeIf { story.builtAt == 0L } ?: if (story.topic == null) Step.OPEN else Step.SEARCH
        store.change(id, Job(id, step, clock())) { it.copy(problem = "") }
        nudge(id)
    }
    fun follow(id: String, on: Boolean) {
        store.change(id) { it.copy(following = on) }
        val story = store.get(id) ?: return
        if (story.builtAt > 0 && !running.containsKey(id)) if (on) store.schedule(Job(id, Step.SEARCH, maxOf(clock(), nextCheck(story, story.checkedAt)))) else store.dropJob(id)
        nudge(id)
    }
    /** [at] belongs to the version the reader has on screen. Anything added after it is still new. */
    fun seen(id: String, at: Long) { store.change(id) { it.copy(seenAt = maxOf(it.seenAt, minOf(at, clock()))) } }
    fun move(id: String, saying: Int, position: Int) {
        store.change(id) { story ->
            if (story.positions.none { it.id == position }) story
            else story.copy(sayings = story.sayings.map { if (it.id == saying) it.copy(position = position, moved = true) else it })
        }
        changed(id)
    }
    suspend fun delete(id: String) {
        stopped(id) { store.delete(id, clock()) }
        for ((key, task) in answering) if (key.startsWith("$id/")) task.cancel()
        changed(id)
    }
    fun restore(id: String) { store.restore(id); store.get(id)?.let(::answerWaiting); nudge(id) }

    // Questions. They run beside the story's steps, so asking neither waits for an update nor holds one back.

    private val answering = ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private fun Story.roomToAsk() = apply { if (asked.count { it.waiting } >= 3) throw IOException("Three questions are still waiting for an answer. Ask this one after them.") }

    fun ask(id: String, input: String) {
        val text = input.trim().replace(Regex("""\s+"""), " ")
        if (text.length < 3) throw IOException("Write a question first.")
        if (text.length > 500) throw IOException("Keep the question under 500 characters.")
        store.change(id) { story ->
            if (story.usable.isEmpty() && story.threads.all { it.comments.isEmpty() }) throw IOException("Parallax hasn’t read anything on this story yet. Ask again in a moment.")
            // The oldest answer makes room, never a question that is still waiting.
            val dropped = if (story.roomToAsk().asked.size < 50) null else story.asked.first { !it.waiting }.id
            story.copy(asked = story.asked.filter { it.id != dropped } + Question(story.nextId, text, clock()), nextId = story.nextId + 1)
        }?.let(::answerWaiting)
        changed(id)
    }
    /** The earlier answer stays until the new one arrives. */
    fun askAgain(id: String, question: Int) {
        store.change(id) { story -> if (story.asked.none { it.id == question && !it.waiting }) story else story.roomToAsk().copy(asked = story.asked.map { if (it.id == question) it.copy(askedAt = maxOf(clock(), it.answeredAt + 1), problem = "") else it }) }?.let(::answerWaiting)
        changed(id)
    }
    fun forget(id: String, question: Int) { store.change(id) { story -> story.copy(asked = story.asked.filter { it.id != question }) }; answering["$id/$question"]?.cancel(); changed(id) }

    /** Also run at the start, so a question asked just before a restart still gets its answer. */
    private fun answerWaiting(story: Story): Unit = story.asked.filter { it.waiting }.forEach { question ->
        val key = "${story.id}/${question.id}"
        val task = scope.launch(start = CoroutineStart.LAZY) { answer(story.id, question.id) }
        if (answering.putIfAbsent(key, task) != null) task.cancel() else {
            task.invokeOnCompletion { failure ->
                answering.remove(key, task)
                // It may have been asked again, or its story restored, just before this ended.
                if (failure == null || failure is CancellationException && scope.isActive) store.get(story.id)?.let(::answerWaiting)
            }
            task.start()
        }
    }
    private suspend fun answer(id: String, question: Int) {
        val story = store.get(id) ?: return
        val asked = story.asked.firstOrNull { it.id == question && it.waiting } ?: return
        val problem = try {
            val request = answerInput(story, asked, Instant.ofEpochMilli(clock()).atOffset(ZoneOffset.UTC).toLocalDate().toString())
            val reply = ai.ask(Tasks.answer, request.text)
            store.change(id) { it.withAnswer(question, reply, request, clock()) }
            null
        } catch (error: LimitReached) { if (store.settings().aiRequests == 0) "AI requests are set to 0 in Settings." else "The limit for ${error.bucket} has been reached. Ask again at ${Instant.ofEpochMilli(error.retryAt)}."
        } catch (error: CancellationException) { throw error
        } catch (error: IOException) { error.message ?: "The connection failed."
        } catch (_: Exception) { "Something went wrong. Ask again." }
        if (problem != null) store.change(id) { story -> story.copy(asked = story.asked.map { if (it.id == question) it.copy(problem = problem) else it }) }
        changed(id)
        // The reader has the answer. Which of its quotes come from articles about something else can follow.
        if (problem == null) try {
            val answered = store.get(id) ?: return
            val points = answered.asked.firstOrNull { it.id == question }?.points.orEmpty()
            if (points.none { it.refs.isNotEmpty() }) return
            val reply = ai.ask(Tasks.quotes.inLanguage("en"), quotesInput(answered, points.map { Claim(it.text, it.refs) }))
            show(id) { it.withQuotes(reply, question, points) }
        } catch (error: CancellationException) { throw error } catch (_: Exception) { }
    }

    fun busy(id: String) = running.containsKey(id)
    /** Stops the story's work, then runs [action] before any of it can start again. */
    private suspend fun stopped(id: String, action: () -> Unit) {
        val current = synchronized(held) { held.add(id); running[id] }
        try { current?.cancelAndJoin(); action() } finally { synchronized(held) { held.remove(id) }; wake.trySend(Unit) }
    }
    private fun nudge(id: String) { changed(id); wake.trySend(Unit) }

    // Steps

    private suspend fun work(id: String) {
        while (true) {
            val job = store.job(id) ?: return
            if (job.runAt > clock()) return
            try {
                run(id, job.step)
            } catch (error: LimitReached) {
                val at = maxOf(error.retryAt, clock() + 60_000)
                store.change(id, job.copy(runAt = at)) { it.copy(problem = "The limit for ${error.bucket} has been reached. This story continues at ${Instant.ofEpochMilli(at)}.") }
                return
            } catch (error: NeedsText) {
                store.dropJob(id)
                store.change(id) { it.copy(needsText = true, problem = error.message.orEmpty()) }
                return
            } catch (error: CancellationException) { throw error
            } catch (error: Exception) {
                val wait = longArrayOf(20_000, 5 * 60_000, HOUR).getOrElse(job.attempts) { 6 * HOUR }
                store.change(id, job.copy(attempts = job.attempts + 1, runAt = clock() + wait)) {
                    it.copy(problem = if (error is IOException) error.message ?: "The connection failed." else "Something went wrong while ${job.step.doing.lowercase()}.")
                }
                return
            } finally { changed(id) }
        }
    }

    private fun save(id: String, next: Step, at: Long = clock(), change: (Story) -> Story = { it }) {
        store.change(id, Job(id, next, at)) { change(it).copy(problem = "") }
        changed(id)
    }
    /** For a result that arrives while its step is still running. */
    private fun show(id: String, change: (Story) -> Story) { store.change(id, change = change); changed(id) }

    private suspend fun run(id: String, step: Step) {
        val story = store.get(id) ?: return store.dropJob(id)
        when (step) {
            Step.OPEN -> open(story)
            Step.NAME -> name(story)
            Step.SEARCH -> search(story)
            // Slow pages must not hold back the comparison. Whatever is left is read with the later pages.
            Step.READ -> { withTimeoutOrNull(FIRST_PAGES_MS) { read(id) }; save(id, Step.GROUP) }
            Step.GROUP -> { group(id); save(id, Step.POSITIONS) }
            Step.POSITIONS -> { compare(id); save(id, Step.DISCUSS) }
            Step.DISCUSS -> { discuss(story); save(id, Step.COMMENTS) }
            Step.COMMENTS -> { comments(id); save(id, Step.EXTEND) }
            Step.EXTEND -> extend(story)
            Step.READ_MORE -> { show(id) { it.copy(pagesAt = 0) }; read(id); save(id, Step.GROUP_MORE) }
            Step.GROUP_MORE -> { group(id); save(id, Step.POSITIONS_MORE) }
            Step.POSITIONS_MORE -> { compare(id); save(id, Step.DONE) }
            Step.DONE -> finish(id)
        }
    }

    private suspend fun open(story: Story) {
        if (story.seed.sentences.isNotEmpty()) return save(story.id, Step.NAME)
        val link = parseLink(story.seed.url)
        val opened = readers.open(link)
        show(story.id) { current ->
            var next = current.nextId
            val own = opened.source?.toSource(Origin.SAVED, clock(), next++)
            val linked = opened.seed.outbound?.let { Source(next++, it, "", PublicWeb.publisher(it), origin = Origin.LINKED, addedAt = clock()) }
            current.copy(seed = opened.seed, sources = current.sources + listOfNotNull(own, linked), threads = listOfNotNull(opened.thread), nextId = next, needsText = false)
        }
        // Replies often say what a short post leaves out, so naming waits a few seconds for them.
        val thread = opened.thread
        if (thread != null && thread.comments.isEmpty()) {
            val filled = withTimeoutOrNull(9_000) { try { readers.comments(thread) } catch (_: IOException) { null } catch (_: LimitReached) { null } }
            if (filled != null) show(story.id) { it.copy(threads = listOf(filled)) }
        }
        save(story.id, Step.NAME)
    }

    private suspend fun name(story: Story) {
        val topic = readTopic(ai.ask(Tasks.name, namingInput(story))) ?: throw AiFailed("The AI could not tell what this post is about.")
        save(story.id, Step.SEARCH) { it.copy(topic = topic) }
    }

    private suspend fun search(story: Story) {
        val topic = story.topic ?: return save(story.id, Step.NAME)
        val now = clock()
        val update = story.builtAt > 0
        val after = if (update && story.coveredAt > 0) Instant.ofEpochMilli(story.coveredAt - DAY).atOffset(ZoneOffset.UTC).toLocalDate().toString() else null
        val results = coroutineScope {
            val requests = topic.queries.map { query -> async { attempt { monid.search(query, topic, news = true, after = after) } } } +
                if (update) emptyList() else listOf(async { attempt { monid.search(topic.queries.first(), topic, news = false) } })
            requests.awaitAll()
        }
        results.firstOrNull { it.isSuccess } ?: throw results.first().exceptionOrNull()!!
        // Take turns between the searches, so that the background found by one is not crowded out by the other.
        val lists = results.mapNotNull { it.getOrNull() }
        val hits = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { rank -> lists.mapNotNull { it.getOrNull(rank) } }
        save(story.id, Step.READ) { it.withCandidates(hits, Origin.SEARCH, if (update) PAGES_PER_UPDATE else PAGES_PER_STORY, now)
            .copy(checkedAt = now, coveredAt = if (results.all { result -> result.isSuccess }) now else it.coveredAt) }
    }
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try { Result.success(block()) }
        catch (error: IOException) { Result.failure(error) } catch (error: LimitReached) { Result.failure(error) }

    private suspend fun read(id: String) = coroutineScope {
        val topic = store.get(id)?.topic
        store.get(id)?.sources.orEmpty().filter { it.state == SourceState.WAITING }.map { source ->
            launch {
                val result = sites.getOrPut(source.publisher) { Mutex() }.withLock { pages.withPermit { readSource(id, source, topic) } }
                show(id) { story -> story.withPage(result) }
            }
        }.joinAll()
    }
    private suspend fun readSource(id: String, source: Source, topic: Topic?): Source {
        val now = clock()
        fun failed(reason: String) = source.copy(state = SourceState.FAILED, reason = reason, addedAt = now)
        return try {
            val article = withTimeoutOrNull(28_000) { readers.readPage(source.url) } ?: return failed("The page took too long to open.")
            val read = article.toSource(source.origin, now, source.id).let { it.copy(title = it.title.ifEmpty { source.title }, published = it.published.ifEmpty { source.published }) }
            // An official record can name its subject differently, so only search results must mention the topic.
            if (read.state == SourceState.READ && source.origin == Origin.SEARCH && topic != null && !topic.fits(read))
                read.copy(state = SourceState.OFF_TOPIC, reason = "About something else.") else read
        } catch (_: PublicWeb.AccessBlocked) { source.copy(state = SourceState.LIMITED, reason = "The publisher refused access.", addedAt = now)
        } catch (error: LimitReached) { source.also { show(id) { it.copy(pagesAt = error.retryAt) } } // Still waiting. See finish().
        } catch (error: IOException) { failed(error.message ?: "The connection failed.")
        } catch (error: IllegalArgumentException) { failed("The page could not be read.") }
    }

    // One request holds a limited amount of text. Each round marks what it contained, so what did not fit goes into the next one.
    private suspend fun group(id: String) {
        while (true) {
            val story = store.get(id) ?: return
            val request = groupInput(story)
            if (request.sent.isEmpty()) return
            val reply = ai.ask(Tasks.group.inLanguage(story.topic?.language ?: "en"), request.text)
            show(id) { it.withEvents(reply, request.sent, clock()) }
        }
    }
    private suspend fun compare(id: String) = coroutineScope { launch { explain(id) }; positions(id) }
    /** What the reader sees when they open an event. The timeline is complete without it, so whatever fails waits for the next update. */
    private suspend fun explain(id: String) = coroutineScope {
        launch { extra { relate(id) } }
        extra { quotes(id) }; extra { look(id) }
    }
    private suspend fun extra(block: suspend () -> Unit) = try { block() } catch (error: CancellationException) { throw error } catch (_: Exception) { }
    /** Decides which quote of each event comes first, and which articles only mention it. */
    private suspend fun quotes(id: String) {
        val story = store.get(id) ?: return
        val events = story.toJudge().ifEmpty { return }
        val reply = ai.ask(Tasks.quotes.inLanguage(story.topic?.searchLanguage ?: "en"), quotesInput(story, events.map { it.claim() }))
        show(id) { it.withQuotes(reply, events) }
    }
    /** One search for each event that the sources only mention. The results are links to read, never sources. */
    private suspend fun look(id: String) {
        val story = store.get(id) ?: return
        val topic = story.topic ?: return
        val items = story.toLook().map { it to story.candidates(it, monid.search(it.query.ifEmpty { it.title }, topic, news = false), clock()) }.ifEmpty { return }
        val reply = if (items.all { it.second.isEmpty() }) com.google.gson.JsonObject() else ai.ask(Tasks.links, linksInput(story, items))
        show(id) { it.withLinks(reply, items, clock()) }
    }
    private suspend fun relate(id: String) {
        val story = store.get(id) ?: return
        val events = story.toRelate().ifEmpty { return }
        val request = relateInput(story, events)
        val reply = ai.ask(Tasks.relate.inLanguage(story.topic?.language ?: "en"), request.text)
        show(id) { it.withRelations(reply, request.sent, events, clock()) }
    }
    private suspend fun positions(id: String) {
        while (true) {
            val story = store.get(id) ?: return
            val request = positionsInput(story)
            if (request.sent.isEmpty()) return
            val reply = ai.ask(Tasks.positions.inLanguage(story.topic?.language ?: "en"), request.text)
            show(id) { it.withPositions(reply, request.sent, clock()) }
        }
    }
    private suspend fun discuss(story: Story) = coroutineScope {
        val now = clock()
        val topic = story.topic ?: return@coroutineScope
        val found = if (story.threads.size < 3) readers.findThreads(topic).filter { new -> story.threads.none { it.id == new.id } } else emptyList()
        // Old threads go quiet. Read them again only while people are still likely to write in them.
        val again = story.threads.filter { it.readAt == 0L || now - it.readAt > 5 * HOUR && now - story.savedAt < 14 * DAY }
        (again + found).take(4).map { thread ->
            launch {
                val filled = try { readers.comments(thread) } catch (_: IOException) { null } catch (_: LimitReached) { null } ?: return@launch
                show(story.id) { it.withThread(filled) }
            }
        }.joinAll()
    }
    private suspend fun comments(id: String) {
        while (true) {
            val story = store.get(id) ?: return
            if (!story.hasUnsortedComments()) return
            val reply = ai.ask(Tasks.comments.inLanguage(story.topic?.language ?: "en"), commentsInput(story))
            show(id) { it.withTalk(reply, story, clock()) }
        }
    }
    private suspend fun extend(story: Story) {
        val topic = story.topic
        val now = clock()
        // On an update, search the web again only if something happened since the last time.
        val due = story.searchedWebAt == 0L || now - story.searchedWebAt > DAY && story.newsAt > story.searchedWebAt
        // Pages that were too slow for the first round still have to be read when there is nothing else to look for.
        val rest = if (story.sources.any { it.state == SourceState.WAITING }) Step.READ_MORE else Step.DONE
        if (topic == null || !due) return save(story.id, rest)
        val pages = try { ai.search(Tasks.extend, "News story: ${topic.name}\nSearch phrases: ${topic.queries.joinToString("; ")}\nToday: ${Instant.ofEpochMilli(now).toString().take(10)}").objects("pages") }
            catch (_: AiFailed) { return save(story.id, rest) } // Not recorded as done, so the next check tries again.
        save(story.id, Step.READ_MORE) { current ->
            val (official, other) = pages.partition { (it.get("official")?.takeIf { v -> v.isJsonPrimitive }?.asBoolean) == true }
            fun hits(list: List<com.google.gson.JsonObject>) = list.map { Hit(it.text("url"), it.text("title"), "") }
            current.withCandidates(hits(official), Origin.OFFICIAL, 4, now).withCandidates(hits(other), Origin.WEB, 4, now).copy(searchedWebAt = now)
        }
    }
    private fun finish(id: String) {
        val now = clock()
        val story = store.change(id) { it.copy(builtAt = if (it.builtAt == 0L) now else it.builtAt, checkedAt = if (it.checkedAt == 0L) now else it.checkedAt, problem = "") } ?: return
        // Pages held back by a limit are read as soon as it allows, not at the next check.
        if (story.pagesAt > 0 && story.sources.any { it.state == SourceState.WAITING }) store.schedule(Job(id, Step.READ_MORE, maxOf(now, story.pagesAt)))
        else if (story.following) store.schedule(Job(id, Step.SEARCH, nextCheck(story, now))) else store.dropJob(id)
    }
}

/** Adds links that are not in the story yet, at most two from one publisher. */
fun Story.withCandidates(hits: List<Hit>, origin: Origin, max: Int, now: Long): Story {
    val known = (sources.map { pageKey(it.url) } + pageKey(seed.url)).toMutableSet()
    val perPublisher = mutableMapOf<String, Int>()
    var next = nextId
    val added = mutableListOf<Source>()
    for (hit in hits) {
        if (added.size >= max) break
        val url = readableResult(hit.url) ?: continue
        val publisher = PublicWeb.publisher(url)
        if (perPublisher.getOrDefault(publisher, 0) >= 2 || !known.add(pageKey(url))) continue
        perPublisher.merge(publisher, 1, Int::plus)
        added.add(Source(next++, url, hit.title.take(300), publisher, readDate(hit.date, now), origin = origin, addedAt = now))
    }
    return copy(sources = sources + added, nextId = next)
}

/** Stores a page. A copy of a report that is already here is listed but adds no second voice. */
fun Story.withPage(page: Source): Story {
    if (source(page.id)?.state != SourceState.WAITING) return this
    val article = page.article()
    val moved = sources.any { it.id != page.id && it.state == SourceState.READ && pageKey(it.url) == pageKey(page.url) }
    val original = if (page.state == SourceState.READ) usable.firstOrNull { it.id != page.id && ArticleText.reprint(it.article(), article) } else null
    val result = when {
        moved && page.state == SourceState.READ -> page.copy(state = SourceState.COPY, sentences = emptyList(), reason = "The same page as another source.")
        original != null -> page.copy(state = SourceState.COPY, copyOf = original.id, sentences = emptyList(), reason = if (original.publisher == page.publisher) "The same report at another address." else "Repeats the report by ${original.publisher}.")
        else -> page
    }
    return copy(sources = sources.map { if (it.id == page.id) result else it })
}
private fun Source.article() = dev.parallax.app.Article(url, title, publisher, published, sentences)

/** Comments are kept once read, even if they later disappear from a shorter reply. */
fun Story.withThread(thread: Thread): Story {
    val old = threads.firstOrNull { it.id == thread.id } ?: return copy(threads = threads + thread)
    val ids = old.comments.map { it.id }.toSet()
    val merged = thread.copy(comments = old.comments + thread.comments.filter { it.id !in ids }, sorted = old.sorted, total = maxOf(old.total, thread.total),
        title = thread.title.ifEmpty { old.title })
    return copy(threads = threads.map { if (it.id == thread.id) merged else it })
}
