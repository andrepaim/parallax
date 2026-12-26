package dev.parallax.desk

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.parallax.app.account.withCancellableCall
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal fun JsonElement?.text(): String = this?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
internal fun JsonObject.text(key: String): String = get(key).text()
internal fun JsonObject.number(key: String): Int = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
internal fun JsonObject.objects(key: String): List<JsonObject> =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.filter { it.isJsonObject }?.map { it.asJsonObject }.orEmpty()

class NotFound : IOException("Nothing was found.")

data class Hit(val url: String, val title: String, val date: String)

/** Monid's free routes only. A route that is not listed as free, or a reply that reports a charge, stops every later call. */
class Monid(private val key: () -> String?, private val usage: Usage, private val base: HttpUrl = "https://api.monid.ai/v1/".toHttpUrl(),
            private val http: OkHttpClient = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS).callTimeout(50, TimeUnit.SECONDS).build()) {
    /** [list] is the field that a complete reply always has, even when it is empty. */
    private enum class Route(val provider: String, val path: String, val bucket: String, val list: String?) {
        SEARCH("tinyfish", "/free/search", Usage.SEARCH, "results"), FETCH("tinyfish", "/free/fetch", Usage.PAGES, "results"),
        REDDIT_POST("sft", "/free/reddit/post", Usage.SOCIAL, null), REDDIT_COMMENTS("sft", "/free/reddit/comments", Usage.SOCIAL, "comments"),
        REDDIT_SEARCH("sft", "/free/reddit/search", Usage.SOCIAL, "posts"), X_REPLIES("sft", "/free/x/replies", Usage.SOCIAL, "replies")
    }
    private val free = mutableSetOf<Route>()
    @Volatile private var stopped: String? = null
    val available get() = key() != null && stopped == null

    private suspend fun post(action: String, body: JsonObject): JsonObject {
        val secret = key() ?: throw IOException("No Monid key. Add it to ~/.config/parallax/retrieval.env.")
        val request = Request.Builder().url(base.resolve(action)!!).header("Authorization", "Bearer $secret")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return withCancellableCall { register ->
            val call = http.newCall(request); register(call)
            call.execute().use { response ->
                when (response.code) {
                    in 200..299 -> Unit
                    401, 402, 403 -> { stopped = "Monid refused the key (${response.code})."; throw IOException(stopped) }
                    404 -> throw NotFound()
                    429 -> throw LimitReached("Monid", System.currentTimeMillis() + 3_600_000)
                    else -> throw IOException("Search service error ${response.code}.")
                }
                val source = response.body!!.source()
                if (source.request(MAX + 1)) throw IOException("The search service returned too much data.")
                JsonParser.parseString(source.readUtf8()).asJsonObject
            }
        }
    }

    private fun zero(price: JsonObject?): Boolean = price != null && price.text("currency") == "USD" &&
        price.get("value").let { it != null && it.isJsonPrimitive && it.asJsonPrimitive.isNumber && it.asDouble == 0.0 }

    private suspend fun run(route: Route, input: String, params: JsonObject, amount: Int = 1): JsonObject {
        stopped?.let { throw IOException(it) }
        val target = JsonObject().apply { addProperty("provider", route.provider); addProperty("endpoint", route.path) }
        if (synchronized(free) { route !in free }) {
            val price = post("inspect", target).get("price")?.takeIf { it.isJsonObject }?.asJsonObject
            // A flat zero price only. Tiers or extra fields could charge for something this check does not see.
            if (price == null || price.keySet() != setOf("type", "amount") || price.text("type") !in setOf("PER_CALL", "PER_RESULT") ||
                !zero(price.get("amount")?.takeIf { it.isJsonObject }?.asJsonObject))
                throw IOException("${route.path} is no longer free, so Parallax did not use it.")
            synchronized(free) { free.add(route) }
        }
        // Another call can have reported a charge while this one was checking its price.
        stopped?.let { throw IOException(it) }
        usage.take(route.bucket, amount)
        val reply = post("run", target.apply { add("input", JsonObject().apply { add(input, params) }) })
        if (!zero(reply.get("cost")?.takeIf { it.isJsonObject }?.asJsonObject)) {
            stopped = "Monid reported a charge for a free route. Parallax stopped using it until the next restart."
            throw IOException(stopped)
        }
        // Monid answers 200 even when the site behind it failed. An error must not look like an empty result.
        when (val status = reply.get("providerResponse")?.takeIf { it.isJsonObject }?.asJsonObject?.number("httpStatus") ?: 0) {
            200 -> if (reply.text("status") != "COMPLETED") throw IOException("The search service did not finish.")
            // A post can be missing. A search cannot, so there it means the search itself was refused.
            403, 404, 410, 451 -> throw if (route == Route.SEARCH || route == Route.REDDIT_SEARCH) IOException("The search service refused the search ($status).") else NotFound()
            429 -> throw LimitReached("Monid", System.currentTimeMillis() + 3_600_000)
            else -> throw IOException("The search service failed" + (if (status > 0) " ($status)." else "."))
        }
        return reply.get("output")?.takeIf { it.isJsonObject }?.asJsonObject?.takeIf { route.list == null || it.get(route.list)?.isJsonArray == true }
            ?: throw IOException("The search service returned no result.")
    }
    private fun params(vararg values: Pair<String, Any?>) = Gson().toJsonTree(values.toMap().filterValues { it != null }).asJsonObject

    suspend fun search(query: String, topic: Topic, news: Boolean, after: String? = null): List<Hit> =
        run(Route.SEARCH, "queryParams", params("query" to query.take(300), "domain_type" to if (news) "news" else "web",
            "language" to topic.searchLanguage, "location" to topic.country, "after_date" to after))
            .objects("results").map { Hit(it.text("url"), it.text("title"), it.text("date")) }

    /** Reads pages in a remote browser. For pages that need JavaScript, not for ones whose publisher refused access. */
    suspend fun pages(urls: List<String>): Map<String, JsonObject> {
        if (urls.isEmpty()) return emptyMap()
        val list = JsonArray().apply { urls.take(10).forEach(::add) }
        return run(Route.FETCH, "body", params("per_url_timeout_ms" to 15_000).apply { add("urls", list) }, urls.take(10).size)
            .objects("results").associateBy { it.text("url") }
    }
    suspend fun redditPost(url: String) = run(Route.REDDIT_POST, "body", params("post" to url))
    suspend fun redditComments(url: String) = run(Route.REDDIT_COMMENTS, "body", params("post" to url, "limit" to 25))
    suspend fun redditSearch(query: String) = run(Route.REDDIT_SEARCH, "body",
        params("query" to query.take(300), "sort" to "relevance", "postedWithin" to "this-month", "limit" to 10)).objects("posts")
    suspend fun xReplies(url: String) = run(Route.X_REPLIES, "body", params("post" to url, "limit" to 50)).objects("replies")

    companion object {
        private const val MAX = 6L * 1024 * 1024
        /** Read each time, so a key added while the desk runs is used. It never leaves this process except to Monid. */
        fun keyFrom(file: Path): String? = runCatching {
            Files.readAllLines(file).firstNotNullOfOrNull { line ->
                line.trim().removePrefix("export ").takeIf { it.startsWith("MONID_API_KEY=") }?.substringAfter('=')?.trim()?.trim('"', '\'')
            }?.takeIf(String::isNotBlank)
        }.getOrNull()
    }
}
