package dev.parallax.app.discovery.topic

import dev.parallax.app.Article
import dev.parallax.app.account.AiFailure
import dev.parallax.app.account.AiProblem
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.PublicWeb
import dev.parallax.app.publicationDate
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.IOException
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale

data class TopicQuery(
    val phrase: String, val language: String, val region: String,
    val start: LocalDate, val end: LocalDate, val searches: Int = 1,
) {
    init {
        require(phrase.isNotBlank() && phrase.length <= 240 && phrase.none { it.isISOControl() })
        require(language in setOf("pt", "en") && region in setOf("BR", "US"))
        require(start <= end && searches in 1..2)
    }
    fun prompt(page: Int): String {
        require(page in 0 until searches)
        val focus = if (page == 0) "Find dated reporting from different publishers on distinct events."
            else "Look for local reporting, original interviews and official decisions missing from national coverage."
        return "$focus Topic: $phrase\nLanguage: $language. Country: $region. Published from $start through $end inclusive. " +
            "Cite up to 10 direct public HTTPS links. One per article. Avoid reprints, social media and previews."
    }
}

enum class Access { REPORT, OFFICIAL, UNDATED, OUTSIDE, COPY, RESTRICTED, UNAVAILABLE, DOCUMENT }
data class TopicHit(
    val url: String, val positions: List<Pair<Int, Int>>, val retrieved: Long, val publisher: String,
    val access: Access, val article: Article? = null, val copyOf: String? = null,
) {
    val date get() = article?.publicationDate(retrieved)
}

enum class Stage { SEARCHING, COMPLETE, PARTIAL, FAILED, CANCELLED }
data class TopicRun(
    val query: TopicQuery, val revision: Long, val stage: Stage = Stage.SEARCHING,
    val hits: List<TopicHit> = emptyList(), val warnings: List<String> = emptyList(),
    val calls: Int = 0, val candidates: Int = 0, val searchedAt: Long = System.currentTimeMillis(),
)

internal fun interface TopicProvider {
    suspend fun search(prompt: String): WebAnswer
}

private fun String.isOfficial() = listOf("gov.br", "jus.br", "leg.br", "gov").any { endsWith(".$it") }
private val correction = Regex("""(?i)\b(correction|corrected|errata|correção|corrigido|retificação)\b""")
private fun terms(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}"), "").split(Regex("[^a-z0-9]+"))
    .filter { it.length >= 3 && it !in setOf("com", "dos", "das", "para", "the", "and", "from", "for") }.toSet()

/** Score on the device. A common headline, date or publisher cannot establish a common origin. */
internal fun order(query: TopicQuery, results: List<TopicHit>): List<TopicHit> {
    val keys = terms(query.phrase)
    fun relevance(hit: TopicHit): Int {
        val article = hit.article ?: return 0
        return terms(article.title).intersect(keys).size * 2 +
            terms(article.sentences.take(3).joinToString(" ")).intersect(keys).size
    }
    val publishers = mutableSetOf<String>()
    val reports = mutableListOf<TopicHit>()
    val rest = mutableListOf<TopicHit>()
    val sorted = results.sortedWith(compareByDescending<TopicHit> { relevance(it) }
        .thenByDescending { it.positions.size }.thenBy { it.positions.first().first }
        .thenBy { it.positions.first().second })
    for (hit in sorted) {
        val article = hit.article
        if (hit.access != Access.REPORT || article == null) {
            rest.add(hit)
            continue
        }
        val copy = reports.firstOrNull {
            val other = requireNotNull(it.article)
            article.url == other.url || article.sentences == other.sentences ||
                (!correction.containsMatchIn(article.title) && !correction.containsMatchIn(other.title) &&
                    article.sentences.size >= 3 && other.sentences.size >= 3 && ArticleText.reprint(article, other))
        }
        if (copy == null) reports.add(hit) else rest.add(hit.copy(access = Access.COPY, copyOf = copy.url))
    }
    val (first, more) = reports.partition { publishers.add(it.publisher) }
    return first + more + rest.sortedBy { it.access }
}

internal class TopicSearch(
    private val provider: TopicProvider, private val read: suspend (String) -> Article,
    private val now: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private suspend fun check(query: TopicQuery, url: String, positions: List<Pair<Int, Int>>): TopicHit {
        val original = PublicWeb.cleanUrl(url)
        val hit = TopicHit(url, positions, now(), PublicWeb.publisher(url), Access.UNAVAILABLE)
        if (original.encodedPath.endsWith(".pdf", true))
            return hit.copy(access = if (original.host.isOfficial()) Access.OFFICIAL else Access.DOCUMENT)
        return try {
            val article = withTimeoutOrNull(25_000) { read(url) }
            classify(query, hit, original.host, article)
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            classify(query, hit, original.host, null)
        }
    }

    private fun classify(query: TopicQuery, hit: TopicHit, host: String, article: Article?): TopicHit {
        if (article == null || article.restricted || article.sentences.isEmpty()) return hit.copy(access = when {
            host.isOfficial() -> Access.OFFICIAL
            article?.restricted == true -> Access.RESTRICTED
            else -> Access.UNAVAILABLE
        })
        val date = article.publicationDate(hit.retrieved)
        val access = when {
            PublicWeb.cleanUrl(article.url).host.isOfficial() -> Access.OFFICIAL
            date == null -> Access.UNDATED
            date !in query.start.toString()..query.end.toString() -> Access.OUTSIDE
            else -> Access.REPORT
        }
        return hit.copy(publisher = article.publisher, article = article, access = access)
    }

    suspend fun run(initial: TopicRun, publish: (TopicRun) -> Unit): TopicRun {
        val query = initial.query
        var run = initial
        val urls = linkedMapOf<String, MutableList<Pair<Int, Int>>>()
        val finished = mutableListOf<TopicHit>()
        var successes = 0
        fun warn(message: String) { run = run.copy(warnings = (run.warnings + message).distinct()) }
        val started = elapsed()
        val done = withTimeoutOrNull(180_000) {
            for (page in 0 until query.searches) {
                ensureActive()
                if (page > 0 && elapsed() - started > 120_000) {
                    warn("Skipped the second request because less than a minute remained.")
                    break
                }
                run = run.copy(calls = page + 1)
                publish(run)
                val answer = try {
                    withTimeoutOrNull(75_000) { provider.search(query.prompt(page)) }
                } catch (_: TimeoutCancellationException) {
                    currentCoroutineContext().ensureActive()
                    null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: AiFailure) {
                    warn(when (failure.problem) {
                        AiProblem.AllowanceUsedUp -> "ChatGPT usage limit reached."
                        AiProblem.NoAccess, AiProblem.NeedsReconnecting -> "Check your ChatGPT connection and access."
                        else -> "ChatGPT could not complete the search."
                    })
                    break
                } catch (_: Exception) {
                    warn("Search unavailable.")
                    break
                }
                if (answer == null) {
                    warn("Search timed out.")
                    break
                }
                successes++
                if (answer.omittedCitations > 0) warn("Some citations were omitted.")
                val newUrls = mutableListOf<String>()
                for ((i, link) in answer.links.withIndex()) {
                    val url = try { PublicWeb.cleanUrl(link.url).toString() }
                    catch (_: IOException) { warn("An unsupported link was skipped."); continue }
                    if (url !in urls) {
                        if (newUrls.size >= 10) { warn("Only the first ten new links per search were checked."); continue }
                        newUrls.add(url)
                    }
                    urls.getOrPut(url) { mutableListOf() }.add(page to (i+1))
                }
                run = run.copy(candidates = urls.size)
                publish(run)
                val channel = Channel<TopicHit>(10)
                val permits = Semaphore(3)
                newUrls.forEach { url ->
                    launch(Dispatchers.IO) {
                        val result = permits.withPermit { check(query, url, urls.getValue(url).toList()) }
                        channel.send(result)
                    }
                }
                repeat(newUrls.size) {
                    finished.add(channel.receive())
                    run = run.copy(hits = finished.toList())
                    publish(run)
                }
            }
            true
        }
        currentCoroutineContext().ensureActive()
        if (done == null) warn("Three-minute limit reached. Showing completed checks.")
        val checked = finished.map { it.copy(positions = urls.getValue(it.url).toList()) }
        val ordered = withContext(Dispatchers.Default) { order(query, checked) }
        return run.copy(hits = ordered, stage = when {
            successes == 0 -> Stage.FAILED
            run.warnings.isNotEmpty() -> Stage.PARTIAL
            else -> Stage.COMPLETE
        })
    }
}
