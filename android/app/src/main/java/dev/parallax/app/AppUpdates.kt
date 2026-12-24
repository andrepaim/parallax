package dev.parallax.app

import dev.parallax.app.account.withCancellableCall
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object AppUpdates {
    private const val RELEASES = "https://github.com/andrepaim/parallax/releases"
    // GitHub's latest endpoint excludes prereleases.
    private const val FEED = "https://api.github.com/repos/andrepaim/parallax/releases?per_page=30"
    private const val TAG = "android-v"
    private const val MAX_BYTES = 2_000_000L
    private val versionPattern = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-alpha\.([1-9][0-9]*))?""")

    // Stable versions follow every alpha with the same major, minor and patch.
    private fun parts(version: String): List<Long>? {
        val groups = versionPattern.matchEntire(version)?.groupValues ?: return null
        return groups.drop(1).map {
            if (it.isEmpty()) Long.MAX_VALUE else it.toIntOrNull()?.toLong() ?: return null
        }
    }

    fun newer(candidate: String, current: String): Boolean {
        val next = requireNotNull(parts(candidate))
        val installed = requireNotNull(parts(current))
        val index = next.indices.firstOrNull { next[it] != installed[it] } ?: return false
        return next[index] > installed[index]
    }

    fun releaseUrl(version: String): String {
        requireNotNull(parts(version))
        return "$RELEASES/tag/$TAG$version"
    }

    fun latest(json: String): String = latest(json, includePreviews = true)

    internal fun latest(json: String, includePreviews: Boolean): String {
        val rows = JSONArray(json)
        var best: String? = null
        for (index in 0 until rows.length()) {
            val release = rows.optJSONObject(index) ?: continue
            if (release.opt("draft") != false) continue
            val tag = release.optString("tag_name")
            if (!tag.startsWith(TAG)) continue
            val version = tag.removePrefix(TAG)
            if (parts(version) == null) continue
            if (!includePreviews && ("-alpha." in version || release.opt("prerelease") == true)) continue
            val assets = release.optJSONArray("assets") ?: continue
            val apk = "parallax-$version.apk"
            val expected = "$RELEASES/download/$tag/$apk"
            val available = (0 until assets.length()).any {
                val asset = assets.optJSONObject(it) ?: return@any false
                asset.optString("browser_download_url") == expected &&
                    (!asset.has("name") || asset.optString("name") == apk) &&
                    (!asset.has("state") || asset.optString("state") == "uploaded")
            }
            if (available && (best == null || newer(version, best))) best = version
        }
        return best ?: throw IOException("No published Android release with a matching APK.")
    }

    // Separate transport with no account, cookies, article URLs or automatic redirects.
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(25, TimeUnit.SECONDS).build()
    }

    suspend fun check(installed: String): String = fetch(FEED.toHttpUrl(), includePreviews = "-alpha." in installed)

    internal suspend fun fetch(feed: HttpUrl, includePreviews: Boolean = true): String = withCancellableCall { register ->
        val request = Request.Builder().url(feed).header("User-Agent", "Parallax-Android")
            .header("Accept", "application/vnd.github+json").build()
        val call = client.newCall(request)
        register(call)
        call.execute().use { response ->
            if (response.code != 200) throw IOException("Release check failed (HTTP ${response.code}).")
            val source = response.body?.source() ?: throw IOException("Missing release feed.")
            if (source.request(MAX_BYTES + 1)) throw IOException("Release feed is too large.")
            latest(source.readUtf8(), includePreviews)
        }
    }
}
