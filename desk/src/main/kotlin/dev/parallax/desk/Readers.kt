package dev.parallax.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.parallax.app.Article
import dev.parallax.app.account.withCancellableCall
import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.PublicWeb
import dev.parallax.app.discovery.readXPost
import dev.parallax.app.discovery.takeWhileBudget
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

/** The reader must paste the text: nothing here can open it. */
class NeedsText(message: String) : IOException(message)

data class Opened(val seed: Seed, val thread: Thread? = null, val source: Article? = null)

private fun sentencesOf(text: String) = text.lineSequence().map { it.trim() }.filter(String::isNotEmpty)
    .flatMap { ArticleText.sentences(it) }.take(160).toList().takeWhileBudget(24_000)

fun openText(text: String): Opened {
    val sentences = sentencesOf(text.take(24_000))
    if (sentences.isEmpty()) throw NeedsText("Paste a link or some text.")
    return Opened(Seed(Site.TEXT, title = sentences.first().take(160), sentences = sentences, pasted = true))
}

class Readers(private val monid: Monid, private val hackerNews: HttpUrl = "https://hn.algolia.com/api/v1/".toHttpUrl(),
              private val http: OkHttpClient = PublicWeb.client, private val clock: () -> Long = System::currentTimeMillis) {

    suspend fun open(link: Link): Opened = when (link.site) {
        Site.X -> openX(link)
        Site.REDDIT -> openReddit(link)
        Site.HACKER_NEWS -> openHackerNews(link)
        else -> openArticle(link)
    }

    private suspend fun openX(link: Link): Opened {
        val post = readXPost(link.url)
        if (post.restricted) throw NeedsText("X didn’t let Parallax read this post. Paste its text to continue.")
        return Opened(Seed(Site.X, post.url, post.sentences.joinToString(" "), post.postAuthor.orEmpty(), post.publishedAt, post.sentences),
            Thread("x-${link.id}", Site.X, post.url, "Replies to ${post.postAuthor}"))
    }

    private suspend fun openReddit(link: Link): Opened {
        val post = try { monid.redditPost(link.url) } catch (error: LimitReached) { throw error } catch (_: NotFound) {
            throw NeedsText("Reddit didn’t let Parallax open this thread. Paste the post or the comments you want to keep.")
        }
        val title = post.text("title")
        if (title.isBlank()) throw NeedsText("Reddit didn’t let Parallax open this thread. Paste the post or the comments you want to keep.")
        val url = readRedditUrl(post.text("url")) ?: link.url
        return Opened(Seed(Site.REDDIT, url, title, "u/" + (post.get("author") as? JsonObject)?.text("handle").orEmpty(),
            readDate(post.text("postedAt"), clock()), listOf(title) + sentencesOf(post.text("text"))),
            Thread("reddit-${link.id}", Site.REDDIT, url, title, post.number("comments")))
    }
    private fun readRedditUrl(url: String) = runCatching { parseLink(url) }.getOrNull()?.takeIf { it.site == Site.REDDIT }?.url

    private suspend fun openHackerNews(link: Link): Opened {
        val item = try { hackerNewsItem(link.id) } catch (_: NotFound) { throw NeedsText("Hacker News has nothing at this link. Paste the text you want to keep.") }
        val title = item.text("title").ifEmpty { plain(item.text("text")).take(160) }
        if (title.isBlank()) throw NeedsText("Hacker News has no readable text at this link. Paste the text you want to keep.")
        val story = item.text("story_id").takeIf { it.isNotEmpty() && it != link.id }
        return Opened(Seed(Site.HACKER_NEWS, link.url, title, item.text("author"), readDate(item.text("created_at"), clock()),
            listOf(title) + sentencesOf(plain(item.text("text"))), outbound = item.text("url").takeIf(String::isNotEmpty)?.let(::readableResult)),
            if (story == null) hackerNewsThread(item) else null)
    }

    private suspend fun openArticle(link: Link): Opened {
        val article = try { readPage(link.url) } catch (error: PublicWeb.AccessBlocked) {
            throw NeedsText("${PublicWeb.publisher(link.url)} didn’t let Parallax open this page. Paste its text to continue.")
        } catch (error: LimitReached) { throw error
        } catch (error: IOException) { throw NeedsText((error.message ?: "This page could not be read.") + " Paste its text to continue.") }
        if (article.restricted) throw NeedsText("${article.publisher} needs a subscription or sign-in. If you can read the page, paste its text.")
        return Opened(Seed(Site.ARTICLE, article.url, article.title, article.publisher, article.publishedAt, article.sentences.take(8)), source = article)
    }

    /** Reads the page from this PC. One that arrives without readable text needs JavaScript and is read once more in a remote browser. A refusal is final. */
    suspend fun readPage(url: String): Article {
        val (final, html) = PublicWeb.fetch(url)
        val direct = try { return ArticleText.extract(final, html, url).let { it.copy(publishedAt = readDate(it.publishedAt, clock())) } }
            catch (error: PublicWeb.AccessBlocked) { throw error } catch (error: IOException) { error }
        if (!monid.available) throw direct
        val page = try { monid.pages(listOf(url))[url] } catch (error: Exception) {
            // A limit is not the page's fault. Whoever asked can come back to it.
            if (error is kotlinx.coroutines.CancellationException || error is LimitReached) throw error
            null
        } ?: throw direct
        return rendered(url, page) ?: throw direct
    }

    internal fun rendered(url: String, page: JsonObject): Article? {
        val lines = page.text("text").lineSequence().map(::markdownText).filter { it.length >= 60 || it.length >= 25 && it.last() in ".!?”\"" }.distinct()
        val sentences = lines.flatMap { ArticleText.sentences(it) }.take(160).toList().takeWhileBudget(24_000)
        if (sentences.size < 3 || sentences.sumOf { it.length } < 240 || page.text("title").isBlank()) return null
        val final = readableResult(page.text("final_url")) ?: url
        return Article(final, page.text("title").take(500), PublicWeb.publisher(final), readDate(page.text("published_date"), clock()), sentences)
    }
    private fun markdownText(line: String): String {
        val text = line.trim()
        if (text.startsWith("#") || text.startsWith("*") || text.startsWith("-") || text.startsWith("|") || text.startsWith("![")) return ""
        return text.replace(Regex("""!\[[^]]*]\([^)]*\)"""), "").replace(Regex("""\[([^]]*)]\([^)]*\)"""), "$1")
            .replace(Regex("""\*\*|__|`|^>\s*"""), "").replace("\\", "").trim()
    }

    // Discussion

    /** Fresh comments for a thread. Fails with [NotFound] when there are none. */
    suspend fun comments(thread: Thread): Thread = when (thread.site) {
        Site.HACKER_NEWS -> hackerNewsThread(hackerNewsItem(thread.id.substringAfter('-')))
        Site.REDDIT -> monid.redditComments(thread.url).objects("comments").mapNotNull {
            comment(it.text("id"), it.text("author"), it.text("text"), it.text("postedAt"), it.number("likes"))
        }.let { thread.copy(comments = it, total = maxOf(thread.total, it.size)) }
        Site.X -> monid.xReplies(thread.url).mapNotNull {
            comment(it.text("id"), "@" + (it.get("author") as? JsonObject)?.text("handle").orEmpty(), it.text("text"), it.text("postedAt"), it.number("likes"))
        }.let { thread.copy(comments = it, total = maxOf(thread.total, it.size)) }
        else -> thread
    }.copy(readAt = clock())

    private fun comment(id: String, author: String, raw: String, posted: String, likes: Int): Comment? {
        val text = raw.replace(Regex("""^(?:@\w+\s+)+"""), "").replace(Regex("""\s+"""), " ").trim()
        if (id.isEmpty() || author.trim('@').isEmpty() || text.length < 15 || text == "[removed]" || text == "[deleted]") return null
        return Comment(id, author, text.take(1200), readDate(posted, clock()), likes)
    }

    /** Threads about the same subject. Two services at once; one failing does not hide the other. */
    suspend fun findThreads(topic: Topic): List<Thread> = coroutineScope {
        val query = topic.discussion.ifBlank { topic.names.take(3).joinToString(" ") }
        if (query.isBlank()) return@coroutineScope emptyList()
        val reddit = async {
            quietly { monid.redditSearch(query) }.orEmpty().filter { it.number("comments") >= 10 && topic.mentioned(it.text("title") + " " + it.text("text")) }
                .sortedByDescending { it.number("comments") }.take(1).mapNotNull {
                    val link = runCatching { parseLink(it.text("url")) }.getOrNull()?.takeIf { l -> l.site == Site.REDDIT } ?: return@mapNotNull null
                    Thread("reddit-${link.id}", Site.REDDIT, link.url, it.text("title"), it.number("comments"))
                }
        }
        val hackerNews = async {
            quietly { get(hackerNews.newBuilder().addPathSegment("search").addQueryParameter("tags", "story").addQueryParameter("query", query)
                .addQueryParameter("numericFilters", "num_comments>15,created_at_i>${clock() / 1000 - 60 * 86400}").build()) }
                ?.objects("hits").orEmpty().filter { topic.mentioned(it.text("title") + " " + it.text("url")) }
                .maxByOrNull { it.number("num_comments") }
                ?.let { listOf(Thread("hn-${it.text("objectID")}", Site.HACKER_NEWS, "https://news.ycombinator.com/item?id=${it.text("objectID")}", it.text("title"), it.number("num_comments"))) }
                .orEmpty()
        }
        reddit.await() + hackerNews.await()
    }
    private suspend fun <T> quietly(block: suspend () -> T): T? = try { block() } catch (_: IOException) { null } catch (_: LimitReached) { null }

    private suspend fun hackerNewsItem(id: String) = get(hackerNews.newBuilder().addPathSegment("items").addPathSegment(id).build())

    private fun hackerNewsThread(item: JsonObject): Thread {
        // Level by level: every opening comment comes before the replies to it, so a limit keeps the widest range of people.
        val comments = mutableListOf<Comment>()
        var total = 0
        var level = item.objects("children")
        while (level.isNotEmpty()) {
            total += level.size
            for (child in level) comment(child.text("id"), child.text("author"), plain(child.text("text")), child.text("created_at"), 0)
                ?.takeIf { comments.size < MAX_COMMENTS }?.let(comments::add)
            level = level.flatMap { it.objects("children") }
        }
        val id = item.text("id")
        return Thread("hn-$id", Site.HACKER_NEWS, "https://news.ycombinator.com/item?id=$id", item.text("title"), total, comments, clock())
    }
    private fun plain(html: String) = Jsoup.parseBodyFragment(html.replace("<p>", "\n<p>")).wholeText().trim()

    private suspend fun get(url: HttpUrl): JsonObject = withCancellableCall { register ->
        val call = http.newCall(Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", "Parallax").build())
        register(call)
        call.execute().use { response ->
            if (response.code == 404) throw NotFound()
            if (!response.isSuccessful) throw IOException("Hacker News search error ${response.code}.")
            val source = response.body!!.source()
            if (source.request(12L * 1024 * 1024)) throw IOException("The Hacker News thread is too large.")
            JsonParser.parseString(source.readUtf8()).asJsonObject
        }
    }

    companion object { const val MAX_COMMENTS = 120 }
}

/** True if the text has one of the topic's names. "Chat Control" is enough for "Chat Control 2.0". */
fun Topic.mentioned(text: String): Boolean {
    if (names.isEmpty()) return true
    val plain = text.lowercase()
    return names.any { name ->
        val words = name.lowercase().let { full -> full.replace(Regex("""\s+v?\d+(\.\d+)*$"""), "").takeIf { ' ' in it } ?: full }
        Regex("""(?<![\p{L}\p{N}])${Regex.escape(words)}(?![\p{L}\p{N}])""").containsMatchIn(plain)
    }
}

private val significant = Regex("""\p{L}{4,}""")
/** Drops only pages that plainly do not match. The AI reads the rest and can still rule a page out. */
fun Topic.fits(page: Source): Boolean {
    if (mentioned((page.sentences + page.title).joinToString(" "))) return true
    val own = significant.findAll((names + queries + name).joinToString(" ").lowercase()).map { it.value }.toSet()
    return significant.findAll(page.title.lowercase()).map { it.value }.toSet().count { it in own } >= 2
}
