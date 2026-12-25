package dev.parallax.app.lab

import dev.parallax.app.account.WebAnswer
import dev.parallax.app.account.withCancellableCall
import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.PublicWeb
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal class LabError(val safeMessage: String) : IOException()

internal data class Topic(val fields: Map<String, String>) {
    val id get() = fields.getValue("id")
    val query get() = fields.getValue("query")
    val start get() = LocalDate.parse(fields.getValue("start"))
    val end get() = LocalDate.parse(fields.getValue("end"))
    val language get() = fields.getValue("language")
    val country get() = fields.getValue("country")

    fun prompt(): String {
        val request = if (language == "pt")
            "Encontre até 20 reportagens distintas com links citados. Inclua fontes primárias."
        else "Find up to 20 distinct reports with cited links. Include primary records."
        return "$query\n$country $language $start $end\n$request"
    }

    companion object {
        // The frozen manifest contains no quoting or embedded commas.
        fun parse(lines: List<String>): List<Topic> {
            val header = lines.first().split(',')
            return lines.drop(1).filter(String::isNotBlank).map { line ->
                val values = line.split(',')
                require(values.size == header.size && '"' !in line)
                Topic(header.zip(values).toMap())
            }
        }
    }
}

internal fun endpoint() = JSONObject().put("provider", "tinyfish").put("endpoint", "/free/search")

internal fun newsRequest(topic: Topic, page: Int): JSONObject {
    require(page in 0..1)
    val params = JSONObject().put("domain_type", "news").put("page", page)
        .put("query", topic.query).put("location", topic.country).put("language", topic.language)
        .put("after_date", topic.start.minusDays(1).toString())
        .put("before_date", topic.end.plusDays(1).toString())
    return endpoint().put("input", JSONObject().put("queryParams", params))
}

private fun free(amount: JSONObject?): Boolean {
    val value = amount?.opt("value") as? Number ?: return false
    return amount.optString("currency") == "USD" && value.toDouble() == 0.0
}

internal fun checkOffer(spec: JSONObject) {
    val price = spec.optJSONObject("price")
    if (spec.optString("provider") != "tinyfish" || spec.optString("endpoint") != "/free/search" ||
        price?.optString("type") != "PER_CALL" || !free(price.optJSONObject("amount")))
        throw LabError("TinyFish free pricing could not be confirmed. No search was sent.")
}

internal fun parseNews(response: JSONObject): List<String> {
    if (!free(response.optJSONObject("cost")))
        throw LabError("Monid did not confirm a zero charge. Check usage before continuing.")
    if (response.optString("status") != "COMPLETED" ||
        response.optJSONObject("providerResponse")?.optInt("httpStatus") != 200)
        throw LabError("TinyFish did not complete the search. Check quota and try later.")
    val items = response.getJSONObject("output").getJSONArray("results")
    return List(minOf(10, items.length())) { items.getJSONObject(it).getString("url") }
}

private val monidClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(45, TimeUnit.SECONDS).build()
}

internal suspend fun monid(key: String, body: JSONObject): JSONObject = withCancellableCall { register ->
    val action = if (body.has("input")) "run" else "inspect"
    val request = Request.Builder().url("https://api.monid.ai/v1/$action")
        .header("Authorization", "Bearer $key")
        .post(body.toString().toRequestBody("application/json".toMediaType())).build()
    val call = monidClient.newCall(request)
    register(call)
    call.execute().use { response ->
        when (response.code) {
            200 -> Unit
            401, 403 -> throw LabError("Monid rejected the key or access. Check the key and permissions.")
            429 -> throw LabError("Monid’s request limit was reached. Wait before retrying.")
            else -> throw LabError("Monid returned HTTP ${response.code}. The run stopped.")
        }
        val source = response.body!!.source()
        if (source.request(4L * 1024 * 1024)) throw LabError("Monid returned too much data.")
        JSONObject(source.readUtf8())
    }
}

private fun clean(raw: String): String? = runCatching {
    val url = PublicWeb.cleanUrl(raw)
    require(url.queryParameterNames.none {
        it.lowercase() in setOf("token", "access_token", "key", "api_key", "signature", "auth", "password")
    })
    url.toString()
}.getOrNull()

private fun identity(url: String) = url.removePrefix("https://").removePrefix("www.")

internal fun merge(a: List<String>, b: List<String>): List<String> =
    (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }
        .distinctBy(::identity).take(20)

internal data class Page(
    val provider: String, val page: Int, val start: Instant, val seconds: Double, val urls: List<String>,
    val omittedCitations: Int = 0
) {
    fun json() = JSONObject().put("provider", provider).put("page", page).put("start", start.toString())
        .put("seconds", seconds).put("urls", JSONArray(urls))
        .apply { if (omittedCitations > 0) put("omittedCitations", omittedCitations) }
}

internal data class PairResult(
    val topic: Topic, val pages: List<Page>, val chatFirst: Boolean, val checks: Map<String, String>
) {
    private fun ranked(name: String) = pages.filter { it.provider == name }.flatMap { it.urls }
        .distinctBy(::identity).take(20)
    val chat = ranked("chatgpt")
    val news = ranked("news")
    val combined = if (chatFirst) merge(chat, news) else merge(news, chat)
    fun count(list: List<String>) = list.count { checks[identity(it)] == "readable" }
    fun json() = JSONObject().put("topic", JSONObject(topic.fields)).put("chatFirst", chatFirst)
        .put("pages", JSONArray(pages.map(Page::json))).put("merged", JSONArray(combined))
        .put("access", JSONObject(checks))
}

internal suspend fun checkArticle(url: String): String {
    return try {
        val (resolved, html) = PublicWeb.fetch(url)
        if (ArticleText.extract(resolved, html, url).restricted) "restricted" else "readable"
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        if (e is PublicWeb.AccessBlocked) "restricted" else "unreadable"
    }
}

internal class Benchmark(
    private val chat: suspend (String) -> WebAnswer,
    private val post: suspend (JSONObject) -> JSONObject,
    private val read: suspend (String) -> String = ::checkArticle
) {
    suspend fun run(
        topics: List<Topic>, round: Int, readLinks: Boolean,
        progress: (String) -> Unit, finished: (PairResult) -> Unit
    ) {
        require(topics.size in 1..10 && round in 1..3)
        progress("Checking free TinyFish pricing…")
        checkOffer(post(endpoint()))
        val cache = mutableMapOf<String, String>()
        topics.forEachIndexed { position, topic ->
            // A Pix-only retry keeps the second slot of the paired trial.
            val index = if (topics.size == 1 && topic.id == "pix") 1 else position
            val prefix = "${position + 1} of ${topics.size}  ·  ${topic.id.uppercase()}"
            val pages = mutableListOf<Page>()
            val providers = listOf("chatgpt", "news")
            val order = if ((index + round) % 2 == 1) providers else providers.reversed()
            for (provider in order) repeat(2) { page ->
                currentCoroutineContext().ensureActive()
                val label = if (provider == "news") "TinyFish" else "ChatGPT"
                progress("$prefix  ·  $label ${page + 1}/2")
                val start = Instant.now()
                val before = System.nanoTime()
                val answer = if (provider == "chatgpt") withTimeout(180_000) { chat(topic.prompt()) } else null
                val raw = answer?.links?.map { it.url } ?: parseNews(post(newsRequest(topic, page)))
                val urls = raw.mapNotNull(::clean)
                if (raw.isNotEmpty() && urls.isEmpty()) throw LabError("$label returned no eligible links.")
                pages += Page(provider, page, start, (System.nanoTime() - before) / 1e9, urls,
                    answer?.omittedCitations ?: 0)
            }
            val pair = PairResult(topic, pages, index % 2 == 0, emptyMap())
            val links = (pair.chat + pair.news).distinctBy(::identity)
            if (readLinks) {
                progress("$prefix  ·  Checking ${links.size} links")
                val permits = Semaphore(3)
                val checks = coroutineScope {
                    links.filter { identity(it) !in cache }.map { url ->
                        async(Dispatchers.IO) { permits.withPermit { identity(url) to read(url) } }
                    }.awaitAll()
                }
                cache.putAll(checks)
            }
            currentCoroutineContext().ensureActive()
            finished(pair.copy(checks = if (readLinks) links.associate { identity(it) to cache.getValue(identity(it)) } else emptyMap()))
        }
    }
}
