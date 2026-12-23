package dev.parallax.app.discovery

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import dev.parallax.app.Article
import dev.parallax.app.account.withCancellableCall
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

private const val xDomain = """(?i:(?:www\.|mobile\.)?(?:x\.com|twitter\.com))"""
private const val handle = """[A-Za-z0-9_]{1,15}"""
private val postPath = Regex("""(?:(?i:https?)://)?$xDomain/($handle|i/web)/status/([1-9][0-9]{0,18})(?:/(?:photo|video)/[1-4])?/?""")
private val profilePath = Regex("""(?i:https?)://$xDomain/($handle)/?""")
private val byline = Regex("""\(@($handle)\)\s*$""")
private val postJson = GsonBuilder().setStrictness(Strictness.STRICT).create()
private const val maxResponse = 256L * 1024

private data class Post(val author: String?, val id: String) {
    fun link(domain: String = "x.com") = "https://$domain/${author ?: "i"}/status/$id"

    fun unavailable() = Article(link(), "", "x.com", "", emptyList(), restricted = true,
        description = "X didn’t return readable public text. This post may be private, deleted or unavailable for embedding. " +
            "If you have access, you can paste the post text.",
        postAuthor = author?.let { "@$it" }.orEmpty())
}

// Match the original path before URL normalization can hide credentials, escapes or dot segments.
private fun String.linkOnly() = trim().substringBefore('#').substringBefore('?')

private fun post(input: String): Post? {
    if (input.length > 4096) return null
    val (_, account, id) = postPath.matchEntire(input.linkOnly())?.groupValues ?: return null
    if (id.toLongOrNull() == null) return null
    return Post(account.takeUnless { it == "i/web" || it == "i" }, id)
}

internal fun xPostUrl(input: String): String? = post(input)?.link()

internal suspend fun readXPost(url: String, client: OkHttpClient = PublicWeb.client): Article {
    val requested = post(url) ?: throw IOException("Enter a valid X post link.")
    val endpoint = "https://publish.x.com/oembed".toHttpUrl().newBuilder()
        .addQueryParameter("url", requested.link("twitter.com"))
        .addQueryParameter("omit_script", "true").addQueryParameter("hide_thread", "true")
        .addQueryParameter("dnt", "true").build()
    val request = Request.Builder().url(endpoint).header("Accept", "application/json")
        .header("User-Agent", "Parallax-Android").header("DNT", "1").header("Sec-GPC", "1").build()
    val data = withCancellableCall { register ->
        val call = client.newCall(request)
        register(call)
        call.execute().use { response ->
            // PublicWeb disables redirects. Never visit a sign-in page or follow a link from the embed.
            if (response.code in 300..499) return@use null
            PublicWeb.checkStatus(response.code)
            val body = response.body ?: return@use null
            if (body.contentType()?.subtype != "json" || body.contentLength() > maxResponse) return@use null
            val source = body.source()
            if (source.request(maxResponse + 1)) return@use null
            source.readUtf8()
        }
    }
    return data?.let { requested.extract(it) } ?: requested.unavailable()
}

private fun JsonObject.string(key: String) = get(key)?.takeIf {
    it.isJsonPrimitive && it.asJsonPrimitive.isString
}?.asString

private fun Post.extract(data: String): Article? {
    val json = try {
        postJson.fromJson(data, JsonObject::class.java)
    } catch (_: JsonParseException) { null } ?: return null
    val profile = json.string("author_url") ?: return null
    val account = profilePath.matchEntire(profile.linkOnly())?.groupValues?.get(1) ?: return null
    val article = Post(account, id)
    val body = Jsoup.parseBodyFragment(json.string("html") ?: return null).body()
    body.select("script, style, iframe, template, noscript, [hidden], [aria-hidden=true]").remove()
    val quote = body.children().firstOrNull { it.normalName() == "blockquote" && it.hasClass("twitter-tweet") }
        ?: return null
    val paragraph = quote.children().firstOrNull { it.normalName() == "p" } ?: return null
    val links = quote.children().filter { it.normalName() == "a" }
    if (links.size > 1) return null
    val permalink = links.singleOrNull()

    // Old handles can still resolve by ID. Require the returned author's profile and every
    // returned status link to agree before attributing a post to that account.
    fun matches(link: String): Boolean {
        val resolved = post(link) ?: return false
        return resolved.id == id && account.equals(resolved.author, ignoreCase = true)
    }
    if (json.has("url") && !matches(json.string("url") ?: return null)) return null
    if (permalink != null && !matches(permalink.attr("href"))) return null
    if (!json.has("url") && permalink == null && !account.equals(author, ignoreCase = true)) return null
    for (key in listOf("id", "id_str")) {
        val value = json.get(key) ?: continue
        if (!value.isJsonPrimitive || value.asString != id) return null
    }
    val attributed = byline.find(quote.ownText())?.groupValues?.get(1)
    if (attributed != null && !account.equals(attributed, ignoreCase = true)) return null

    paragraph.select("blockquote, .twitter-tweet, .twitter-quoted-tweet").remove()
    val text = paragraph.text().trim()
    if (text.isBlank() || text.length > 25_000) return null
    val sentences = ArticleText.sentences(text)
    if (sentences.isEmpty() || sentences.size > 500) return null
    val title = "@$account · " + text.take(120) + if (text.length > 120) "…" else ""
    return Article(article.link(), title, "x.com", postDate(permalink?.text().orEmpty()), sentences,
        postAuthor = "@$account")
}

private val dateFormats = listOf(
    DateTimeFormatter.ofPattern("MMMM d, uuuu", Locale.ENGLISH),
    DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH),
    DateTimeFormatter.ofPattern("d 'de' MMMM 'de' uuuu", Locale.forLanguageTag("pt-BR"))
).map { it.withResolverStyle(ResolverStyle.STRICT) }

private fun postDate(value: String) = dateFormats.firstNotNullOfOrNull {
    try { LocalDate.parse(value, it).toString() } catch (_: DateTimeParseException) { null }
}.orEmpty()
