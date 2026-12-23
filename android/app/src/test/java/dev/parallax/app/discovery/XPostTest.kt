package dev.parallax.app.discovery

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class XPostTest {
    private val link = "https://x.com/Reporter/status/123"
    private val paragraph = "A ponte abriu!<br>São Paulo &amp; Santos."
    private val html = """<blockquote class="twitter-tweet"><p lang="pt">$paragraph</p>
        — Repórter (@Reporter) <a href="$link?ref_src=widget">5 de maio de 2014</a></blockquote>"""
    private fun embed(markup: String = html) = JSONObject().put("url", link)
        .put("author_url", "https://twitter.com/Reporter").put("html", markup)

    private fun read(
        data: String, url: String = link, status: Int = 200, type: String = "application/json",
        inspect: (Request) -> Unit = {}
    ) = runBlocking {
        val client = PublicWeb.client.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .header("Location", "https://foreign.example/login").body(data.toResponseBody(type.toMediaType())).build()
        }.build()
        readXPost(url, client)
    }

    @Test fun canonicalLinksDropTrackingAndRecognizeMobileMediaAndIdOnlyRoutes() {
        for (host in listOf("x.com", "twitter.com", "www.twitter.com", "mobile.X.com", "mobile.twitter.com")) {
            for (protocol in listOf("https://", "http://", "")) {
                assertEquals(link, xPostUrl("  $protocol$host/Reporter/status/123/?s=20&user=secret#tag "))
                assertEquals(link, xPostUrl("$protocol$host/Reporter/status/123/photo/1"))
                assertEquals(link, xPostUrl("$protocol$host/Reporter/status/123/video/2"))
                for (route in listOf("i/status", "i/web/status")) {
                    assertEquals("https://x.com/i/status/123", xPostUrl("$protocol$host/$route/123"))
                }
            }
        }
    }

    @Test fun rejectsCredentialsForeignDomainsMalformedIdsAndOtherPagesBeforeNetworking() {
        val invalid = listOf(
            "x.com", "twitter.com/name", "http://x.com/search?q=bridge", "//x.com/name/status/123",
            "https://x.com@foreign.example/Reporter/status/123", "https://secret:x@x.com/name/status/123",
            "https://x.com.foreign.example/name/status/123", "https://x.com:8080/name/status/123",
            "javascript:https://x.com/name/status/123", "https://x.com/a/../Reporter/status/123",
            "https://x.com/a%2Fb/status/123", "x.com/@name/status/123", "x.com/abcdefghijklmnop/status/123",
            "x.com/name/status/0", "x.com/name/status/1a", "x.com/name/status/9223372036854775808",
            "x.com/name/status/123/other", "$link/photo/9", "$link/../../other/status/123"
        )
        for (url in invalid) {
            assertNull(url, xPostUrl(url))
            assertThrows(IOException::class.java) { read("", url) { error("Unexpected request for $url") } }
        }
    }

    @Test fun sendsOnlyCanonicalPostToPublicEmbedEndpointAndRestoresAuthorForIdOnlyLink() {
        assertFalse(PublicWeb.client.followRedirects)
        assertFalse(PublicWeb.client.followSslRedirects)
        val article = read(embed().toString(), "mobile.twitter.com/i/web/status/123?secret#private") { request ->
            assertEquals("GET", request.method)
            assertEquals("https", request.url.scheme)
            assertEquals("publish.x.com", request.url.host)
            assertEquals("/oembed", request.url.encodedPath)
            assertEquals("https://twitter.com/i/status/123", request.url.queryParameter("url"))
            for (name in listOf("omit_script", "hide_thread", "dnt")) assertEquals("true", request.url.queryParameter(name))
            assertFalse("secret" in request.url.toString() || "private" in request.url.toString())
            assertNull(request.header("Cookie"))
            assertNull(request.header("Authorization"))
        }
        assertEquals(link, article.url)
        assertEquals("@Reporter", article.postAuthor)
        assertEquals("x.com", article.publisher)
        assertEquals("2014-05-05", article.publishedAt)
        assertEquals(listOf("A ponte abriu!", "São Paulo & Santos."), article.sentences)
        assertFalse(article.restricted)
    }

    @Test fun publicEmbedCanResolveAnOldHandleById() {
        val data = """{"url":"https:\/\/x.com\/Interior\/status\/463440424141459456","author_name":"U.S. Department of the Interior","author_url":"https:\/\/x.com\/Interior","html":"\u003Cblockquote class=\"twitter-tweet\" data-dnt=\"true\"\u003E\u003Cp lang=\"en\" dir=\"ltr\"\u003ESunsets don&#39;t get much better than this one over \u003Ca href=\"https:\/\/x.com\/GrandTetonNPS?ref_src=twsrc%5Etfw\"\u003E@GrandTetonNPS\u003C\/a\u003E. \u003Ca href=\"https:\/\/x.com\/hashtag\/nature?src=hash&amp;ref_src=twsrc%5Etfw\"\u003E#nature\u003C\/a\u003E \u003Ca href=\"https:\/\/x.com\/hashtag\/sunset?src=hash&amp;ref_src=twsrc%5Etfw\"\u003E#sunset\u003C\/a\u003E \u003Ca href=\"http:\/\/t.co\/YuKy2rcjyU\"\u003Epic.twitter.com\/YuKy2rcjyU\u003C\/a\u003E\u003C\/p\u003E&mdash; U.S. Department of the Interior (@Interior) \u003Ca href=\"https:\/\/x.com\/Interior\/status\/463440424141459456?ref_src=twsrc%5Etfw\"\u003EMay 5, 2014\u003C\/a\u003E\u003C\/blockquote\u003E\n\n","width":550,"height":null,"type":"rich","cache_age":"3153600000","provider_name":"X","provider_url":"https:\/\/x.com","version":"1.0"}"""
        val result = read(data, "https://twitter.com/TwitterDev/status/463440424141459456")
        assertEquals("https://x.com/Interior/status/463440424141459456", result.url)
        assertEquals("@Interior", result.postAuthor)
        assertEquals("2014-05-05", result.publishedAt)
        assertTrue(result.title.startsWith("@Interior"))
        assertEquals("Sunsets don't get much better than this one over @GrandTetonNPS. #nature #sunset pic.twitter.com/YuKy2rcjyU",
            result.sentences.joinToString(" "))
    }

    @Test fun shortPostsExcludeEmbeddedScriptsBylinesAndQuotedPosts() {
        val markup = html.replace(paragraph, """Yes.<script>malicious()</script><span hidden>hidden</span>""")
            .replace("</p>", """</p><blockquote class="twitter-tweet"><p>Quoted text.</p></blockquote>""") +
            """<script src="https://foreign.example/script"></script>"""
        val result = read(embed(markup).toString())
        assertEquals(listOf("Yes."), result.sentences)
        assertFalse(result.restricted)
    }

    @Test fun wrongPostMixedAttributionMalformedAndMissingEmbedsCannotBecomeEvidence() {
        for (data in listOf(
            embed().put("url", "$link/else").toString(),
            embed().put("url", link.replace("123", "124")).toString(),
            embed().put("id_str", "124").toString(),
            embed().put("id", 124).toString(),
            embed().put("author_url", "https://x.com/Other").toString(),
            embed().put("author_url", "https://foreign.example/Reporter").toString(),
            embed(html.replace("@Reporter", "@Other")).toString(),
            embed(html.replace("123", "124")).toString(),
            embed(html.replace(link, "https://foreign.example/Reporter/status/123")).toString(),
            embed(html.replace(paragraph, "")).toString(),
            embed("<p>Login required</p>").toString(),
            "not JSON", "{}", embed().toString() + " ".repeat(262_144)
        )) {
            val result = read(data)
            assertTrue(result.restricted)
            assertTrue(result.sentences.isEmpty())
            assertEquals(link, result.url)
        }
    }

    @Test fun blockedRedirectsAndRemovedPostsKeepPasteFallbackWithoutReadingErrorContent() {
        for (status in listOf(301, 302, 307, 308, 401, 403, 404, 410, 429)) {
            val result = read(embed().toString(), "$link?secret", status)
            assertTrue(result.restricted)
            assertTrue(result.sentences.isEmpty())
            assertEquals("", result.title)
            assertEquals(link, result.url)
            assertEquals("@Reporter", result.postAuthor)
            assertTrue(result.description.orEmpty().contains("paste"))
        }
        assertTrue(read(embed().toString(), type = "text/html").restricted)
        assertEquals("", read("", "x.com/i/status/123", 404).postAuthor)
        assertThrows(IOException::class.java) { read("", status = 500) }
    }
}
