package dev.parallax.app.discovery

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ArticleTextTest {
    private val paragraphs = """
        <p>The council voted on Tuesday to repair the central bridge after months of public consultation. The plan received unanimous support from all nine elected members.</p>
        <p>Engineers said that construction would begin next month and last approximately six weeks. The existing pedestrian walkway will remain open throughout the construction period.</p>
    """.trimIndent()

    @Test fun structuredDateMustDescribeThisArticle() {
        val address = "https://example.com/story"
        val report = """{"@type":"NewsArticle","mainEntityOfPage":{"@id":"$address#story"},
            "datePublished":"2025-01-03","dateModified":"2026-03-01"}"""
        fun publication(data: String, meta: String = "") = ArticleText.extract(address,
            """$meta<script type="application/ld+json">$data</script><h1>Road</h1><article>$paragraphs</article>""").publishedAt
        assertEquals("2025-01-03", publication("""{"@graph":[$report]}"""))
        assertEquals("2025-01-04", publication(report, """<meta name="pubdate" content="2025-01-04">"""))
        assertEquals("", publication(report.replace(address, "$address/other")))
        assertEquals("", publication("""{"related":$report}"""))
        assertEquals("", publication("""[$report,${report.replace("2025", "2024")}]"""))
        assertEquals("", publication(report.replace("NewsArticle", "Event")))
        assertEquals("", publication(report.dropLast(1)))
        assertEquals("", publication(report.replace("2025-01-03", "Yesterday morning")))
        assertEquals("", publication(report.replace("2025-01-03", "2025-02-30")))
        val timestamp = report.replace("2025-01-03", "2025-01-03T00:00:00Z")
        assertEquals("2025-01-03T00:00:00Z", publication("[$report,$timestamp]"))
        val evening = timestamp.replace("00:00:00Z", "23:30:00-03:00")
        val utc = timestamp.replace("03T00:00", "04T02:30")
        assertEquals("2025-01-04T02:30:00Z", publication("[$report,$evening]"))
        assertEquals("2025-01-04T02:30:00Z", publication("[$utc,$evening]"))
    }

    @Test fun governmentBylineIgnoresModificationTime() {
        val html = """<h1>Report</h1><div id="plone-document-byline">
            <span class="documentPublished">Publicado em <span class="value">07/01/2025 17h25</span></span>
            <span class="documentModified">Atualizado em <span class="value">10/01/2025 18h10</span></span>
            </div><article>$paragraphs</article>"""
        assertEquals("2025-01-07", ArticleText.extract("https://www.gov.br/page", html).publishedAt)
        assertEquals("", ArticleText.extract("https://www.gov.br/page", html.replace("Publicado", "Atualizado")).publishedAt)
    }

    @Test fun keepsVisibleArticleSentencesAndExcludesNavigationAndHiddenText() {
        val article = ArticleText.extract("https://example.com/article?utm_source=mail", """
            <html><head><meta property="og:title" content="Bridge approved"><meta property="article:published_time" content="2026-12-22"></head>
            <body><nav><p>Navigation should not be part of the story, even if it contains a very long paragraph.</p></nav><article>$paragraphs<p hidden>This secret sentence should not appear in any extracted visible article text at all.</p></article></body></html>
        """.trimIndent())
        assertEquals("Bridge approved", article.title)
        assertEquals("2026-12-22", article.publishedAt)
        assertEquals("https://example.com/article", article.url)
        assertEquals(4, article.sentences.size)
        assertFalse(article.sentences.any { it.contains("secret") || it.contains("Navigation") })
        assertTrue(article.sentences.first().endsWith("consultation."))
    }

    @Test fun keepsCorrectionsAndShortQuotesWithinAStory() {
        val article = ArticleText.extract("https://example.com/story",
            "<h1>Vote</h1><article>$paragraphs<p>“No.”</p><p>Correction: six weeks.</p><p><a href='/'>More</a></p></article>")
        assertTrue("“No.”" in article.sentences)
        assertTrue("Correction: six weeks." in article.sentences)
        assertFalse("More" in article.sentences)
    }

    @Test fun pastedCopyKeepsProvenanceAndTreatsMarkupAsText() {
        val body = paragraphs.replace("<p>", "").replace("</p>", "\n") + "<aside>Unverified.</aside>"
        val copy = ArticleText.pasted("https://example.com/story", "Copy", body)
        assertTrue(copy.pasted)
        assertTrue(copy.sentences.joinToString("").contains("<aside>Unverified.</aside>"))
        assertEquals("example.com", copy.publisher)
    }

    @Test(expected = IOException::class)
    fun pasteRequiresSubstantialText() {
        ArticleText.pasted("https://example.com/story", "Title", "Too short.")
    }

    @Test fun keepsOnlyPublicMetadataWhenStructuredPaywallIncludesBodyText() {
        val article = ArticleText.extract("https://example.com/a?utm_source=mail", """
            <meta property="og:title" content="Bridge approved">
            <meta property="og:description" content="Council approves repairs on Tuesday.">
            <meta name="date" content="2026-12-22">
            <script type="application/ld+json">{"isAccessibleForFree":false,"articleBody":"Private"}</script>
            <article>$paragraphs</article>
        """)
        assertTrue(article.restricted)
        assertEquals("https://example.com/a", article.url)
        assertEquals("Bridge approved", article.title)
        assertEquals("Council approves repairs on Tuesday.", article.description)
        assertEquals("2026-12-22", article.publishedAt)
        assertTrue(article.sentences.isEmpty())
    }

    @Test fun explicitGatesInBothLanguagesNeverExposeTeaserOrUseGateAsTitle() {
        for (message in listOf("Subscribe to continue reading", "Sign in to read the full article", "Assine para continuar lendo", "Exclusivo para assinantes")) {
            val article = ArticleText.extract("https://example.com/a", "<h1>$message</h1><article>$paragraphs</article>")
            assertTrue(message, article.restricted)
            assertTrue(article.title.isEmpty())
            assertTrue(article.sentences.isEmpty())
            assertNull(article.description)
        }
    }

    @Test fun genericSubscriptionAndSignInBannersDoNotBlockReadableStories() {
        val article = ArticleText.extract("https://example.com/a", """
            <header>Sign in or subscribe today</header>
            <h1>Vote</h1><article>$paragraphs</article>
            <aside>Subscribe to our newsletter. No subscription required.</aside>
            <div hidden>Subscribe to continue reading</div>
        """)
        assertFalse(article.restricted)
        assertEquals(4, article.sentences.size)
    }

    @Test fun gateReachedAfterRedirectKeepsOriginalArticleLinkAndRequestsAHeadline() {
        val article = ArticleText.extract("https://accounts.example/login?next=secret",
            "<title>Sign in</title><main>Subscribers only</main>", originalUrl = "https://paper.example/bridge")
        assertTrue(article.restricted)
        assertTrue(article.title.isEmpty())
        assertEquals("https://paper.example/bridge", article.url)
        assertEquals("paper.example", article.publisher)
    }

    @Test fun refusesJavaScriptShellInsteadOfInventingArticleText() {
        try { ArticleText.extract("https://example.com/a", "<h1>Story</h1><main>Enable JavaScript</main>"); fail("Accepted shell") }
        catch (_: IOException) { }
    }

    @Test fun recognizesReprintsAcrossDifferentPublishers() {
        val first = ArticleText.extract("https://first.example/a", "<h1>Bridge approved</h1><article>$paragraphs</article>")
        val second = ArticleText.extract("https://second.example/a", "<h1>Council vote</h1><article>$paragraphs</article>")
        assertTrue(ArticleText.reprint(first, second))
    }

    @Test fun redirectedLoginPageCannotBecomeArticleEvidence() {
        val url = "https://example.org/coverage"
        for (content in listOf("", paragraphs)) {
            val article = ArticleText.extract("https://account.example.org/login",
                "<title>Sign in</title><main>$content</main>", url)
            assertTrue(article.restricted)
            assertEquals(url, article.url)
            assertTrue(article.title.isEmpty())
            assertTrue(article.sentences.isEmpty())
        }
    }
}
