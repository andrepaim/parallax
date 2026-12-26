package dev.parallax.desk

import dev.parallax.app.discovery.PublicWeb

// What the page receives. Text from other sites stays plain text here and is inserted as text by the page.

/** [dated] supports only the date. [passing] comes from an article about something else. */
data class Passage(val source: Int?, val title: String, val url: String, val publisher: String, val date: String, val before: String, val quote: String, val after: String,
    val dated: Boolean = false, val passing: Boolean = false)
data class SayingView(val id: Int, val position: Int, val passage: Passage, val by: String, val count: Int, val site: String?, val at: Long)
data class EventView(val id: Int, val date: String, val end: String?, val stated: Boolean, val planned: Boolean, val title: String, val text: String,
    val at: Long, val saved: Boolean, val sayings: List<SayingView>, val passages: List<Passage>,
    val read: List<Reading>, val looked: Boolean = false, val relation: NoteView? = null, val related: Boolean = false)
data class PositionView(val id: Int, val name: String, val summary: String, val sources: Int, val comments: Int, val holders: String, val sayings: List<SayingView>)
data class NoteView(val text: String, val passages: List<Passage>)
data class ConflictView(val about: String, val first: String, val firstPassage: Passage, val second: String, val secondPassage: Passage, val note: String)
data class PointView(val text: String, val discussion: Boolean, val passages: List<Passage>)
/** [newer] counts the sources read since the answer was written. */
data class QuestionView(val id: Int, val text: String, val waiting: Boolean, val answeredAt: Long, val points: List<PointView>, val missing: String, val problem: String, val read: Int, val newer: Int)
data class SourceView(val id: Int, val title: String, val url: String, val publisher: String, val date: String, val state: SourceState, val reason: String, val origin: Origin)
data class ThreadView(val title: String, val url: String, val site: String, val read: Int, val total: Int)
data class StoryView(val id: String, val headline: String, val summary: NoteView?, val seed: Map<String, Any?>, val savedAt: Long, val doing: String, val stage: String,
    val problem: String, val needsText: Boolean, val following: Boolean, val checkedAt: Long, val nextCheck: Long?, val seenAt: Long, val builtAt: Long,
    val provisional: Boolean, val events: List<EventView>, val question: String, val positions: List<PositionView>, val agreed: List<NoteView>, val open: List<NoteView>,
    val conflicts: List<ConflictView>, val sources: List<SourceView>, val threads: List<ThreadView>, val fresh: Int, val waiting: Int, val asked: List<QuestionView>, val at: Long)
data class Row(val id: String, val headline: String, val origin: String, val site: String, val savedAt: Long, val doing: String, val problem: String, val needsText: Boolean,
    val marks: List<Map<String, Any>>, val split: List<Int>, val fresh: Int, val seenAt: Long, val sources: Int, val events: Int, val newsAt: Long, val following: Boolean, val waiting: Int)

private fun Story.isNew(at: Long) = builtAt > 0 && at > maxOf(builtAt, seenAt)

private fun Story.passage(ref: Ref): Passage? {
    val source = source(ref.source) ?: return null
    val quote = quote(ref) ?: return null
    return Passage(source.id, source.title, source.url, source.publisher, source.published, source.sentences.getOrNull(ref.sentence - 1).orEmpty(), quote,
        source.sentences.getOrNull(ref.sentence + 1).orEmpty())
}
private fun Story.view(note: Note) = NoteView(note.text, note.refs.mapNotNull(::passage)).takeIf { it.passages.isNotEmpty() }

private fun Story.view(saying: Saying) = passage(saying.ref)?.let { SayingView(saying.id, saying.position, it, saying.speaker, 1, null, saying.addedAt) }

private fun passage(thread: Thread, comment: Comment) = Passage(null, thread.title, when (thread.site) {
    Site.HACKER_NEWS -> "https://news.ycombinator.com/item?id=${comment.id}"
    Site.X -> "https://x.com/i/status/${comment.id}"
    else -> thread.url
}, thread.site.label, comment.posted, "", comment.text, "")

private fun Story.view(question: Question) = QuestionView(question.id, question.text, question.waiting, question.answeredAt, question.points.filter(::supports).map { point ->
    PointView(point.text, point.refs.isEmpty(), (clearestFirst(point.text, point.refs - point.dated.toSet()) + point.dated).mapNotNull { passage(it)?.copy(dated = it in point.dated, passing = it.source in point.passing) } + point.comments.mapNotNull { said ->
        threads.firstOrNull { it.id == said.thread }?.let { thread -> thread.comments.firstOrNull { it.id == said.comment }?.let { passage(thread, it) } } })
}.filter { it.passages.isNotEmpty() }, question.missing, question.problem, question.read.size, if (question.answeredAt == 0L) 0 else usable.count { it.id !in question.known })

/** One example stands for everyone in a thread who made the point; each person counts once. */
private fun Story.view(talk: Talk): SayingView? {
    val thread = threads.firstOrNull { it.id == talk.thread } ?: return null
    val example = thread.comments.firstOrNull { it.id == talk.example } ?: return null
    return SayingView(-1, talk.position, passage(thread, example),
        "Commenter on ${thread.site.label}", people(listOf(talk)), thread.site.label, talk.addedAt)
}
private fun Story.people(list: List<Talk>): Int = list.flatMap { talk ->
    val comments = threads.firstOrNull { it.id == talk.thread }?.comments.orEmpty().associateBy { it.id }
    talk.comments.mapNotNull { comments[it] }.map { talk.thread.substringBefore('-') to it.author }
}.toSet().size

/** With fewer than two held positions there is no disagreement to show. */
private fun Story.positionViews(): List<PositionView> = positions.map { position ->
    val said = sayings.filter { it.position == position.id && quote(it.ref) != null }
    val talk = talk.filter { it.position == position.id }
    PositionView(position.id, position.name, position.summary, said.map { it.ref.source }.toSet().size, people(talk),
        said.map { it.speaker }.distinctBy { it.substringBefore(',').lowercase() }.take(3).joinToString("; "), said.mapNotNull(::view) + talk.mapNotNull(::view))
}.takeIf { all -> all.count { it.sources + it.comments > 0 } >= 2 }.orEmpty()

private fun Source.reading() = Reading(title.ifEmpty { url }, url, publisher, published, origin == Origin.OFFICIAL)
private fun Story.timeline(positions: List<PositionView>): List<EventView> {
    val savedDay = seed.published.take(10)
    if (events.isEmpty()) {
        // Until the sources are compared, the pages' own dates and headlines make the first timeline.
        return usable.filter { it.published.isNotEmpty() }.map {
            EventView(it.id, it.published.take(10), null, false, false, it.title, it.publisher, it.addedAt, false, emptyList(),
                listOfNotNull(passage(Ref(it.id, 0))), listOf(it.reading()))
        }.sortedByDescending { it.date }
    }
    val shown = positions.flatMap { it.sayings }
    val saved = events.filter { savedDay.isNotEmpty() && it.date.isNotEmpty() && !it.planned && it.date <= savedDay }.maxByOrNull { it.date }?.id
    val byEvent = sayings.associate { it.id to it.event }
    return events.map { event ->
        val own = shown.filter { it.id >= 0 && byEvent[it.id] == event.id } +
            talk.filter { it.event == event.id }.mapNotNull(::view).filter { t -> positions.any { it.id == t.position } }
        EventView(event.id, event.date, event.end, event.stated, event.planned, event.title, event.text, event.addedAt, event.id == saved,
            own.sortedBy { it.site != null }, (if (event.judged.isEmpty()) clearestFirst(event.title + " " + event.text, event.refs) else event.refs)
                .mapNotNull { passage(it)?.copy(dated = it in event.dated, passing = it.source in event.passing) },
            (event.refs.filter { quote(it) != null && it.source !in event.passing }.map { it.source }.distinct().map { source(it)!!.reading() } + event.found).distinctBy { pageKey(it.url) }.sortedBy { !it.official }.take(5),
            event.lookedAt > 0, event.relation?.takeIf { note -> note.refs.all { quote(it) != null } }?.let(::view), event.relatedAt > 0)
    }.sortedWith(compareByDescending<EventView> { it.date.ifEmpty { if (it.planned) "9999" else "0" } }.thenByDescending { it.id })
}

private fun Story.fresh() = events.count { isNew(it.addedAt) } + sayings.count { isNew(it.addedAt) && quote(it.ref) != null } + talk.count { isNew(it.addedAt) }
private fun Story.title() = headline.ifEmpty { topic?.name ?: seed.title.ifEmpty { seed.sentences.joinToString(" ").take(140) } }.ifEmpty { seed.url }
private fun doing(job: Job?, busy: Boolean) = if (job == null || job.step == Step.DONE || !busy) "" else job.step.doing

/** [at] is when the story was read. The page returns it to say how much the reader has seen. */
fun Story.view(job: Job?, busy: Boolean, at: Long = 0): StoryView {
    val positions = positionViews()
    return StoryView(id, title(), summary?.let(::view), mapOf("site" to seed.site.label, "social" to seed.site.social, "url" to seed.url, "title" to seed.title, "author" to seed.author,
        "published" to seed.published, "text" to if (seed.site == Site.ARTICLE) seed.title else seed.sentences.joinToString(" ").take(700), "pasted" to seed.pasted),
        savedAt, doing(job, busy), job?.step?.name.orEmpty(), problem, needsText, following, checkedAt, job?.runAt?.takeIf { !busy }, seenAt, builtAt,
        events.isEmpty(), timeline(positions), question, positions, agreed.mapNotNull(::view), open.mapNotNull(::view),
        conflicts.mapNotNull { c -> val a = passage(c.firstRef); val b = passage(c.secondRef); if (a == null || b == null) null else ConflictView(c.about, c.first, a, c.second, b, c.note) },
        sources.map { SourceView(it.id, it.title, it.url, it.publisher, it.published, it.state, it.reason, it.origin) },
        threads.filter { it.comments.isNotEmpty() }.map { ThreadView(it.title, it.url, it.site.label, it.comments.size, it.total) }, fresh(),
        sources.count { it.state == SourceState.WAITING }, asked.map(::view), at)
}

fun Story.row(job: Job?, busy: Boolean): Row {
    val positions = positionViews()
    val timeline = timeline(positions)
    val origin = when (seed.site) {
        Site.TEXT -> "From text you pasted"
        Site.ARTICLE -> "From an article in " + (runCatching { PublicWeb.publisher(seed.url) }.getOrNull() ?: seed.author)
        else -> if (seed.author.isEmpty()) "From ${seed.site.label}" else "From a post by ${seed.author} on ${seed.site.label}"
    }
    return Row(id, title(), origin, seed.site.label, savedAt, doing(job, busy), problem, needsText,
        timeline.filter { it.date.isNotEmpty() }.map { mapOf("date" to it.date, "new" to isNew(it.at), "planned" to it.planned) }, positions.map { it.sources },
        fresh(), maxOf(seenAt, builtAt), usable.size, timeline.size, newsAt, following, sources.count { it.state == SourceState.WAITING })
}

/** Changed stories first, then stories still being built, then the most recently active. */
fun List<Row>.ordered() = sortedWith(compareByDescending<Row> { it.fresh > 0 }.thenByDescending { it.doing.isNotEmpty() || it.needsText }.thenByDescending { maxOf(it.newsAt, it.savedAt) })
