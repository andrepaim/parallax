package dev.parallax.desk

import dev.parallax.app.Article

enum class Site(val label: String) { X("X"), REDDIT("Reddit"), HACKER_NEWS("Hacker News"), ARTICLE("Article"), TEXT("Pasted text");
    val social get() = this == X || this == REDDIT || this == HACKER_NEWS }

/** What the reader saved. Social posts are discussion, so they never count as sources. */
data class Seed(val site: Site = Site.ARTICLE, val url: String = "", val title: String = "", val author: String = "",
    val published: String = "", val sentences: List<String> = emptyList(), val pasted: Boolean = false, val outbound: String? = null)

data class Topic(val name: String = "", val language: String = "en", val country: String = "US",
    val queries: List<String> = emptyList(), val names: List<String> = emptyList(),
    val searchLanguage: String = "en", val discussion: String = "")

enum class SourceState { WAITING, READ, COPY, OFF_TOPIC, LIMITED, FAILED }
enum class Origin { SAVED, LINKED, SEARCH, WEB, OFFICIAL, PASTED }

data class Source(val id: Int = 0, val url: String = "", val title: String = "", val publisher: String = "", val published: String = "",
    val sentences: List<String> = emptyList(), val origin: Origin = Origin.SEARCH, val state: SourceState = SourceState.WAITING,
    val reason: String = "", val copyOf: Int? = null, val addedAt: Long = 0, val grouped: Boolean = false, val placed: Boolean = false)

data class Comment(val id: String = "", val author: String = "", val text: String = "", val posted: String = "", val likes: Int = 0)
data class Thread(val id: String = "", val site: Site = Site.HACKER_NEWS, val url: String = "", val title: String = "", val total: Int = 0,
    val comments: List<Comment> = emptyList(), val readAt: Long = 0, val sorted: Set<String> = emptySet())

/** One stored sentence. Quotes are always looked up from here, never taken from an AI reply. */
data class Ref(val source: Int = 0, val sentence: Int = 0)

/** [dated] are the refs that only say when it happened. [passing] are the sources that are about something else and only mention it.
 * [judged] is the refs that were checked for this, so a new one is noticed. An event that is only mentioned gets one search with [query],
 * and [found] is what it gave. [relation] says what connects the event to what the reader saved, or is empty if the sources show nothing. */
data class Event(val id: Int = 0, val date: String = "", val end: String? = null, val stated: Boolean = false, val planned: Boolean = false,
    val title: String = "", val text: String = "", val refs: List<Ref> = emptyList(), val addedAt: Long = 0,
    val dated: List<Ref> = emptyList(), val passing: Set<Int> = emptySet(), val judged: Set<Ref> = emptySet(),
    val query: String = "", val found: List<Reading> = emptyList(), val lookedAt: Long = 0, val relation: Note? = null, val relatedAt: Long = 0)
/** An article to read about an event. Parallax has read it, unless a search [found] it for this event alone. */
data class Reading(val title: String = "", val url: String = "", val publisher: String = "", val date: String = "", val official: Boolean = false, val found: Boolean = false)
data class Position(val id: Int = 0, val name: String = "", val summary: String = "", val addedAt: Long = 0)

/** Something a person or an organisation said in a source, placed under a position. */
data class Saying(val id: Int = 0, val position: Int = 0, val event: Int? = null, val ref: Ref = Ref(), val speaker: String = "",
    val moved: Boolean = false, val addedAt: Long = 0)
/** Comments making one position's point. [example] is shown and the rest are counted. */
data class Talk(val position: Int = 0, val thread: String = "", val comments: List<String> = emptyList(), val example: String = "",
    val event: Int? = null, val addedAt: Long = 0)

data class Note(val text: String = "", val refs: List<Ref> = emptyList())
data class Conflict(val about: String = "", val first: String = "", val firstRef: Ref = Ref(), val second: String = "", val secondRef: Ref = Ref(), val note: String = "")

data class Said(val thread: String = "", val comment: String = "")
/** One statement of an answer, with the stored sentences or comments behind it. [dated] and [passing] are as in [Event]. */
data class Point(val text: String = "", val refs: List<Ref> = emptyList(), val comments: List<Said> = emptyList(),
    val dated: List<Ref> = emptyList(), val passing: Set<Int> = emptySet())
/** Something the reader asked. It waits for an answer while [askedAt] is later than [answeredAt]. [read] is the sources that were
 * sent, and [known] also counts those that did not fit. */
data class Question(val id: Int = 0, val text: String = "", val askedAt: Long = 0, val answeredAt: Long = 0, val points: List<Point> = emptyList(),
    val missing: String = "", val problem: String = "", val read: Set<Int> = emptySet(), val known: Set<Int> = emptySet()) {
    val waiting get() = askedAt > answeredAt && problem.isEmpty()
}

enum class Step(val doing: String) {
    OPEN("Opening the link"), NAME("Finding out what this is about"), SEARCH("Looking for reporting"), READ("Reading pages"),
    GROUP("Comparing what the sources say"), POSITIONS("Finding the points of view"), DISCUSS("Reading the discussion"),
    COMMENTS("Grouping comments"), EXTEND("Looking for official records"), READ_MORE("Reading more pages"),
    GROUP_MORE("Adding to the timeline"), POSITIONS_MORE("Checking the points of view"), DONE("")
}

/** [pagesAt] is when a limit lets the waiting pages be read. [coveredAt] is the last time every search succeeded, so a later one looks back that far. */
data class Story(
    val id: String = "", val savedAt: Long = 0, val seed: Seed = Seed(), val topic: Topic? = null,
    val headline: String = "", val summary: Note? = null, val sources: List<Source> = emptyList(), val threads: List<Thread> = emptyList(),
    val events: List<Event> = emptyList(), val question: String = "", val positions: List<Position> = emptyList(),
    val sayings: List<Saying> = emptyList(), val talk: List<Talk> = emptyList(), val agreed: List<Note> = emptyList(),
    val open: List<Note> = emptyList(), val conflicts: List<Conflict> = emptyList(),
    val following: Boolean = true, val builtAt: Long = 0, val seenAt: Long = 0, val checkedAt: Long = 0, val newsAt: Long = 0,
    val searchedWebAt: Long = 0, val pagesAt: Long = 0, val coveredAt: Long = 0, val nextId: Int = 1, val needsText: Boolean = false, val problem: String = "", val notices: Set<String> = emptySet(),
    val asked: List<Question> = emptyList(),
) {
    fun source(id: Int) = sources.firstOrNull { it.id == id }
    /** Pages whose text supports the story. Copies and pages about something else are listed but never used. */
    val usable get() = sources.filter { it.state == SourceState.READ }
    /** One statement can rest on several sentences, so it goes when any of them does. */
    fun supports(point: Point) = point.refs.all { quote(it) != null }
    fun quote(ref: Ref) = source(ref.source)?.takeIf { it.state == SourceState.READ }?.sentences?.getOrNull(ref.sentence)
}

internal fun Article.toSource(origin: Origin, now: Long, id: Int) = Source(id, url, title, publisher, publishedAt, sentences, origin,
    if (restricted) SourceState.LIMITED else SourceState.READ, if (restricted) "This page needs a subscription or sign-in." else "", addedAt = now)
