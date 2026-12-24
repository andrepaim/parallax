package dev.parallax.app

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class AppUpdatesTest {
    private fun row(version: String): String {
        val tag = "android-v$version"
        val apk = "parallax-$version.apk"
        val url = "https://github.com/andrepaim/parallax/releases/download/$tag/$apk"
        return """{"tag_name":"$tag","draft":false,"assets":[{"name":"$apk","state":"uploaded","browser_download_url":"$url"}]}"""
    }

    @Test fun `compares every component numerically with stable builds after all matching alphas`() {
        val versions = listOf("0.5.0-alpha.9", "0.5.0-alpha.10", "0.5.0-alpha.2147483647", "0.5.0",
            "0.5.1-alpha.1", "0.5.10", "0.10.0", "1.0.0-alpha.1", "10.0.0")
        for (candidate in versions) for (current in versions) {
            assertEquals(versions.indexOf(candidate) > versions.indexOf(current), AppUpdates.newer(candidate, current))
        }
        assertEquals("https://github.com/andrepaim/parallax/releases/tag/android-v0.5.0-alpha.10",
            AppUpdates.releaseUrl("0.5.0-alpha.10"))
        assertThrows(IllegalArgumentException::class.java) { AppUpdates.releaseUrl("0.5.0/../../latest") }
    }

    @Test fun `selects highest published Android version with a canonical uploaded APK`() {
        val high = row("9.0.0")
        val bad = listOf("null", "42", "{}", high.replace("android-v", "v"),
            high.replace("false", "true"), high.replace("false", "\"false\""), high.replace("\"draft\"", "\"unknown\""),
            high.replace("uploaded", "starter"), high.replace("andrepaim/", "other/"),
            high.replace("download/android-v9", "download/android-v8"), high.replace(".apk", ".apk.sha256"),
            high.replaceFirst("parallax-9", "wrong-9"), high.replaceAfter("\"assets\":", "[]}"),
            row("0.6.0-alpha.0"), row("9.0.0-beta.1"), row("9.0.0-alpha.01"), row("9.0"),
            row("9.0.0-alpha.9999999999999999999"), row("9.0.0/extra"))
        val invalid = bad.joinToString(",")
        assertThrows(IOException::class.java) { AppUpdates.latest("[$invalid]") }
        val alpha = row("0.5.0-alpha.10").replace("\"assets\":[", "\"prerelease\":true,\"assets\":[null,")
        assertEquals("0.5.0-alpha.10", AppUpdates.latest("[$alpha,$invalid,${row("0.5.0-alpha.9")}]"))
        assertEquals("0.5.0", AppUpdates.latest("[${row("0.5.0")},$alpha]"))
        assertThrows(IOException::class.java) { AppUpdates.latest("[]") }
    }

    @Test fun stableInstallsSkipFuturePreviewsButAlphaCanUpgradeToStable() {
        val preview = row("1.1.0-alpha.1")
        val mislabeled = row("1.2.0").replace("false", """false,"prerelease":true""")
        val current = row("1.0.0")
        assertEquals("1.0.0", AppUpdates.latest("[$preview,$mislabeled,$current]", includePreviews = false))
        assertEquals("1.1.0-alpha.1", AppUpdates.latest("[$preview,$current]", includePreviews = true))
        assertTrue(AppUpdates.newer("1.0.0", "0.9.0-alpha.1"))
    }

    @Test fun `manual retry recovers from HTTP errors redirects oversized and malformed feeds`() = runBlocking {
        MockWebServer().use { server ->
            val feed = server.url("/releases?per_page=30")
            val body = "[${row("0.5.0-alpha.1")}]"
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/unexpected")))
            server.enqueue(MockResponse().setChunkedBody(body + " ".repeat(2_000_000), 8192))
            server.enqueue(MockResponse().setBody("malformed"))
            server.enqueue(MockResponse().setBody(body))
            repeat(4) { assertTrue(runCatching { AppUpdates.fetch(feed) }.isFailure) }
            assertEquals("0.5.0-alpha.1", AppUpdates.fetch(feed))
            assertEquals(5, server.requestCount)
            repeat(5) {
                val request = server.takeRequest()
                assertEquals("GET", request.method)
                assertEquals("/releases?per_page=30", request.path)
                assertEquals(0L, request.bodySize)
                for (header in listOf("Authorization", "Cookie", "Referer")) assertNull(request.getHeader(header))
            }
        }
    }

    @Test fun `cancelled update check stops a blocked request`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val feed = server.url("/releases")
            val job = launch(Dispatchers.Default) { AppUpdates.fetch(feed) }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            withTimeout(3000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
        }
    }
}
