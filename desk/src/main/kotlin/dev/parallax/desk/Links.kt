package dev.parallax.desk

import dev.parallax.app.discovery.PublicWeb
import dev.parallax.app.discovery.xPostUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

data class Link(val site: Site, val url: String, val id: String = "") {
    /** What makes two links the same. Short Reddit links leave out the community, and some X links leave out the account. */
    val key get() = if (site == Site.REDDIT || site == Site.X) "${site.name.lowercase()}:$id" else url
}

private val redditPost = Regex("""(/(?:r|user)/[^/]+)?/comments/([a-z0-9]{4,12})(?:/.*)?""", RegexOption.IGNORE_CASE)
private val redditShort = Regex("""/([a-z0-9]{4,12})/?""", RegexOption.IGNORE_CASE)

/** The same post reached through different addresses must give the same link, so that it is saved once. */
fun parseLink(input: String): Link {
    val value = input.trim().let { if ("://" in it.take(12)) it else "https://$it" }
    xPostUrl(value)?.let { return Link(Site.X, it, it.substringAfterLast('/')) }
    val url = PublicWeb.cleanUrl(value)
    val host = url.host.removePrefix("www.").removePrefix("old.").removePrefix("new.").removePrefix("m.")
    when (host) {
        "reddit.com" -> {
            redditPost.matchEntire(url.encodedPath)?.let {
                val id = it.groupValues[2].lowercase()
                return Link(Site.REDDIT, "https://www.reddit.com${it.groupValues[1]}/comments/$id/", id)
            }
            throw IOException("Open the Reddit post and copy the address from there. This link does not name one post.")
        }
        "redd.it" -> redditShort.matchEntire(url.encodedPath)?.let {
            val id = it.groupValues[1].lowercase()
            return Link(Site.REDDIT, "https://www.reddit.com/comments/$id/", id)
        }
        "news.ycombinator.com" -> {
            val id = url.queryParameter("id")?.takeIf { it.length in 1..12 && it.all(Char::isDigit) }
            if (url.encodedPath == "/item" && id != null) return Link(Site.HACKER_NEWS, "https://news.ycombinator.com/item?id=$id", id)
        }
        "x.com", "twitter.com" -> throw IOException("Paste the link to one X post. Profiles and lists can’t be saved.")
    }
    return Link(Site.ARTICLE, url.toString())
}

/** Several links on separate lines or separated by spaces become separate stories. Anything else is text. */
fun splitInput(input: String): List<String>? {
    val parts = input.trim().split(Regex("""\s+""")).filter(String::isNotEmpty)
    return parts.takeIf { it.isNotEmpty() && it.size <= 20 && it.all(::looksLikeLink) }
}
private fun looksLikeLink(part: String): Boolean {
    if (part.startsWith("http://", true) || part.startsWith("https://", true)) return part.toHttpUrlOrNull() != null
    return Regex("""[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}/\S*""", RegexOption.IGNORE_CASE).matches(part)
}

private val unreadable = setOf("youtube.com", "youtu.be", "facebook.com", "instagram.com", "tiktok.com", "linkedin.com", "x.com", "twitter.com",
    "reddit.com", "threads.net", "threads.com", "pinterest.com", "news.google.com", "t.co", "news.ycombinator.com")

/** Search results that can be an article: not a home page, a video or a social network. */
fun readableResult(raw: String): String? = try {
    val url = PublicWeb.cleanUrl(raw)
    val publisher = PublicWeb.publisher(url.toString())
    if (publisher in unreadable || url.host in unreadable || url.encodedPath.trim('/').isEmpty()) null else url.toString()
} catch (_: Exception) { null }

/** Two addresses of one page: ignores www, a trailing slash and AMP markers. */
fun pageKey(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return url
    val path = parsed.encodedPath.trimEnd('/').removeSuffix("/amp").removeSuffix(".amp")
    return parsed.host.removePrefix("www.").removePrefix("amp.") + path + (parsed.encodedQuery?.let { "?$it" } ?: "")
}
