package dev.parallax.app.discovery

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ArticleTextTest {
    private val paragraphs = """
        <p>The council voted on Tuesday to repair the central bridge after months of public consultation. The plan received unanimous support from all nine elected members.</p>
        <p>Engineers said that construction would begin next month and last approximately six weeks. The existing pedestrian walkway will remain open throughout the construction period.</p>
    """.trimIndent()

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

    @Test fun refusesStructuredPaywallEvenWhenBodyTextIsPresent() {
        try {
            ArticleText.extract("https://example.com/a", "<h1>Paid article</h1><script type='application/ld+json'>{\"isAccessibleForFree\":false}</script><article>$paragraphs</article>")
            fail("Extracted paywalled article")
        } catch (_: IOException) { }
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
}
