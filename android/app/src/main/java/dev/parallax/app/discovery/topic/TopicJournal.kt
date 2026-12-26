package dev.parallax.app.discovery.topic

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import dev.parallax.app.discovery.PublicWeb
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Local metadata only. The separate article library owns any saved bodies. */
data class TopicItem(
    val url: String, val title: String, val publisher: String, val date: String,
    val fingerprint: String, val change: String, val firstSeen: Long, val changed: Long, val read: Boolean = false,
    val marker: String? = null,
)
data class TopicCheck(val time: Long, val count: Int, val newCount: Int, val changedCount: Int, val partial: Boolean,
    val start: String, val end: String, val searchedAt: Long = 0)
data class FollowedTopic(
    val id: String, val phrase: String, val language: String, val region: String, val days: Int,
    val searches: Int, val items: List<TopicItem>, val checks: List<TopicCheck>, val paused: Boolean = false, val muted: Boolean = false,
    val watch: Watch? = null, val lastAttempt: Long = 0,
) {
    fun query(end: LocalDate) = TopicQuery(phrase, language, region, end.minusDays(days - 1L), end, searches)
    fun matches(query: TopicQuery) = query(query.end) == query
}

internal fun TopicQuery.days() = ChronoUnit.DAYS.between(start, end) + 1

internal fun digest(text: String) = MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

internal fun observe(run: TopicRun, previous: FollowedTopic?, at: Long): FollowedTopic {
    val q = run.query
    require(run.stage in listOf(Stage.PARTIAL, Stage.COMPLETE) && q.days() in 1L..366L)
    require(previous == null || previous.matches(q) && !previous.paused &&
        q.end >= LocalDate.parse(previous.checks.first().end))
    val prior = previous?.items.orEmpty().associateBy { it.url }
    val items = linkedMapOf<String, TopicItem>()
    var added = 0
    var changed = 0
    for (hit in run.hits.filter { it.access == Access.REPORT }.take(20)) {
        val article = hit.article ?: continue
        if (article.title.isBlank() || article.publisher.isBlank()) continue
        val url = PublicWeb.cleanUrl(article.url).toString()
        if (url in items || url.length > 2048) continue
        val old = prior[url]
        val fingerprint = digest(article.title + "\n" + article.sentences.joinToString("\n"))
        if (old?.fingerprint == fingerprint) {
            items[url] = old
            continue
        }
        if (old == null) added++ else changed++
        val marker = article.correctionMarker()
        val label = when {
            old == null -> "New report"
            marker != null && marker != old.marker -> "Possible correction"
            else -> "Text changed"
        }
        items[url] = TopicItem(url, article.title.take(500), article.publisher, hit.date.orEmpty(),
            fingerprint, label, old?.firstSeen ?: at, at, marker = marker)
    }
    require(items.isNotEmpty())
    // A missing result is neither a withdrawal nor proof that a report vanished.
    val retained = (items.values + prior.values.filter { it.url !in items }
        .sortedByDescending { it.url == previous?.watch?.url }).take(40)
    val check = TopicCheck(at, items.size, added, changed, run.stage == Stage.PARTIAL, q.start.toString(), q.end.toString(), run.searchedAt)
    return FollowedTopic(previous?.id ?: UUID.randomUUID().toString(), q.phrase, q.language, q.region,
        q.days().toInt(), q.searches, retained, (listOf(check) + previous?.checks.orEmpty()).take(12), muted = previous?.muted == true,
        watch = previous?.watch, lastAttempt = previous?.lastAttempt ?: 0L)
}

internal class TopicJournal private constructor(file: File) {
    private val disk = AtomicFile(file)
    private val mutex = Mutex()
    private val codec = Gson()
    val topics = MutableStateFlow<List<FollowedTopic>>(emptyList())
    private var loaded = false
    val loadProblem = MutableStateFlow(false)

    suspend fun resetUnreadable() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (loaded || !loadProblem.value) return@withLock
            disk.delete()
            check(!disk.baseFile.exists())
            topics.value = emptyList()
            loadProblem.value = false
            loaded = true
        }
    }

    suspend fun load() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (loaded) return@withLock
            try {
                readJournal()
                loaded = true
                loadProblem.value = false
            } catch (e: Exception) {
                loadProblem.value = true
                throw e
            }
        }
    }

    private fun readJournal() {
        val stored = try { disk.readFully() } catch (e: java.io.FileNotFoundException) {
            if (disk.baseFile.exists()) throw e else null
        }
        if (stored != null) {
            val rows = codec.fromJson(String(stored, Charsets.UTF_8), Array<FollowedTopic>::class.java)
            validate(rows.toList())
            topics.value = rows.toList()
        }
    }

    private fun validate(rows: List<FollowedTopic>) {
        require(rows.size <= 12)
        for (topic in rows) {
            require(topic.days in 1..366 && topic.checks.size in 1..12 && topic.items.size <= 40)
            topic.query(LocalDate.now(java.time.ZoneOffset.UTC))
            require(topic.id.isNotBlank() && topic.items.isNotEmpty())
            topic.checks.forEach { require(topic.query(LocalDate.parse(it.end)).start == LocalDate.parse(it.start)) }
            topic.watch?.let { watch -> require(topic.items.any { it.url == watch.url && watchable(it) }) }
            topic.items.forEach {
                PublicWeb.cleanUrl(it.url)
                require(it.title.isNotBlank() && it.fingerprint.length == 64 && it.publisher.isNotBlank())
            }
        }
    }

    suspend fun update(transform: (List<FollowedTopic>) -> List<FollowedTopic>) {
        load()
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = transform(topics.value)
                validate(next)
                val bytes = codec.toJson(next).toByteArray()
                ensureActive()
                val stream = disk.startWrite()
                try {
                    stream.write(bytes)
                    disk.finishWrite(stream)
                } catch (e: Exception) {
                    disk.failWrite(stream)
                    throw e
                }
                check(disk.readFully().contentEquals(bytes))
                topics.value = next
            }
        }
    }

    companion object {
        @Volatile private var instance: TopicJournal? = null
        fun shared(context: Context) = instance ?: synchronized(this) {
            instance ?: TopicJournal(File(context.applicationContext.noBackupFilesDir, "topics.json")).also { instance = it }
        }
    }
}
