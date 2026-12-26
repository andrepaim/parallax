package dev.parallax.app.discovery

import dev.parallax.app.account.withCancellableCall
import kotlinx.coroutines.ensureActive
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal object PublicWeb {
    class AccessBlocked : IOException("The publisher requires access or blocked this article.")

    private const val MAX_BYTES = 2 * 1024 * 1024
    private val tracking = setOf("fbclid", "gclid", "dclid", "msclkid", "mc_cid", "mc_eid", "igshid", "_ga", "_gl")
    internal val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also { addresses ->
                if (addresses.isEmpty() || addresses.any { !isPublic(it) }) throw IOException("This address is not a public website.")
            }
        })
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    fun cleanUrl(value: String): HttpUrl {
        val parsed = value.trim().toHttpUrlOrNull() ?: throw IOException("Enter a complete HTTP or HTTPS article URL.")
        val url = if (!parsed.isHttps && parsed.port == 80) parsed.newBuilder().scheme("https").port(443).build() else parsed
        if (!url.isHttps) throw IOException("The article must support a secure HTTPS connection.")
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port !in setOf(80, 443))
            throw IOException("Only public article URLs on standard web ports are supported.")
        val host = url.host.lowercase().trimEnd('.')
        if (!host.contains('.') && !host.contains(':') || host == "localhost" ||
            listOf(".localhost", ".local", ".internal", ".test", ".invalid", ".onion").any { host.endsWith(it) })
            throw IOException("This address is not a public website.")
        if ((host.contains(':') || host.all { it.isDigit() || it == '.' }) && !isPublic(InetAddress.getByName(host)))
            throw IOException("This address is not a public website.")
        return url.newBuilder().fragment(null).apply {
            url.queryParameterNames.filter { it.lowercase().startsWith("utm_") || it.lowercase() in tracking }
                .forEach { removeAllQueryParameters(it) }
        }.build()
    }

    fun isPublic(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val b = address.address.map { it.toInt() and 255 }
        if (b.size == 4) {
            val (a, c, d) = b
            return !(a == 0 || a == 10 || a == 127 || a >= 224 ||
                a == 100 && c in 64..127 || a == 169 && c == 254 || a == 172 && c in 16..31 ||
                a == 192 && (c == 0 && d in setOf(0, 2) || c == 88 && d == 99 || c == 168) || a == 198 && c in 18..19 ||
                a == 198 && c == 51 && d == 100 || a == 203 && c == 0 && d == 113)
        }
        // Only ordinary global unicast; exclude transition, benchmarking and documentation ranges.
        return b.size == 16 && b[0] in 0x20..0x3f &&
            !(b[0] == 0x20 && b[1] == 0x01 && (b[2] <= 1 || b[2] == 0x0d && b[3] == 0xb8)) &&
            !(b[0] == 0x20 && b[1] == 0x02) && !(b[0] == 0x3f && b[1] == 0xff)
    }

    suspend fun fetch(value: String) = fetchPage(value, true)
    internal suspend fun fetchMonitored(value: String) = fetchPage(value, false)

    private suspend fun fetchPage(value: String, allowRedirects: Boolean): Pair<String, String> {
        val operation = coroutineContext
        return withCancellableCall { register ->
            var url = cleanUrl(value)
            repeat(6) { redirect ->
                operation.ensureActive()
                val request = Request.Builder().url(url)
                    .header("User-Agent", "Parallax/0.2 (article reader)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
                    .header("DNT", "1").header("Sec-GPC", "1").build()
                val call = client.newCall(request)
                register(call)
                call.execute().use { response ->
                    if (response.code in setOf(301, 302, 303, 307, 308)) {
                        if (!allowRedirects) throw IOException("The monitored URL changed.")
                        if (redirect == 5) throw IOException("The article redirected too many times.")
                        val location = response.header("Location") ?: throw IOException("The article returned an invalid redirect.")
                        val target = url.resolve(location) ?: throw IOException("The article returned an invalid redirect.")
                        if (url.isHttps && !target.isHttps) throw IOException("The article redirected to an insecure connection.")
                        url = cleanUrl(target.toString())
                    } else {
                        checkStatus(response.code)
                        val body = response.body ?: throw IOException("The article response was empty.")
                        val type = body.contentType()
                        if (type?.subtype !in setOf("html", "xhtml+xml")) throw IOException("This URL is not an HTML article.")
                        if (body.contentLength() > MAX_BYTES) throw IOException("The article page is too large to read safely.")
                        val output = ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                operation.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (output.size() + count > MAX_BYTES) throw IOException("The article page is too large to read safely.")
                                output.write(buffer, 0, count)
                            }
                        }
                        return@withCancellableCall url.toString() to output.toString(type?.charset(Charsets.UTF_8)?.name() ?: "UTF-8")
                    }
                }
            }
            throw IOException("The article redirected too many times.")
        }
    }

    fun checkStatus(code: Int) {
        when (code) {
            in 200..299 -> return
            401, 402, 403 -> throw AccessBlocked()
            404, 410 -> throw IOException("The article is no longer available.")
            429 -> throw IOException("The publisher is temporarily limiting requests.")
            else -> throw IOException("The publisher returned HTTP $code.")
        }
    }

    fun publisher(url: String): String {
        val parsed = cleanUrl(url)
        return when (val domain = parsed.topPrivateDomain() ?: parsed.host) {
            "bbc.co.uk", "bbc.com" -> "bbc.com"
            else -> domain
        }
    }
}
