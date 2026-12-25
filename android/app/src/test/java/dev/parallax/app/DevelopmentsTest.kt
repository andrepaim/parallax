package dev.parallax.app

import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.Discovery
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DevelopmentsTest {
    private val seed = Article("https://g1.globo.com/cidade/noticia", "Câmara aprova verba para transporte",
        "g1.globo.com", "2025-06-10", listOf("A cidade investirá R$ 1 milhão."))
    private val previous = Story(seed, savedAt = 10, followed = true)
    @Test fun topicReadRestoresAccessWithoutMovingOldClaimsToNewText() {
        val restricted = previous.copy(seed = seed.copy(restricted = true, sentences = emptyList()),
            overviewEvidence = listOf(Detail(0, 0)))
        val update = topicRead(restricted, seed, 11)
        assertTrue(update.archive)
        assertTrue(update.story.followed)
        assertEquals(seed, update.story.seed)
        assertNull(update.story.overviewEvidence)
    }

    private val html = """
        <meta property="article:published_time" content="2025-06-10T09:00:00-03:00">
        <h1>Mais verba para transporte</h1><div class="mc-article-body">
        <p>A prefeitura anunciou no início da tarde que o projeto terá um orçamento de dois milhões de reais.</p>
        <p>A medida será implementada em todos os bairros e inclui transporte público gratuito aos sábados.</p>
        <p>Segundo a prefeitura, o programa beneficiará os moradores que trabalham aos fins de semana.</p></div>
    """
    private val revised = ArticleText.extract(seed.url, html)
    private val news = "https://www.bbc.com/portuguese/articles/test"
    private val report = """
        <h1>City votes on a budget for free buses</h1><article>
        <p>The city council approved a pilot program to provide free transport every Saturday.</p>
        <p>The new budget sets a ceiling on spending, according to the official council minutes.</p>
        <p>The trial is expected to bring a substantial increase in the number of people taking the bus to work.</p>
        </article>
    """
    private val match = """{"matches":[{"sourceIndex":0,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}],
        "claims":[{"seedSentence":0,"evidence":[{"sourceIndex":0,"sentenceIndex":1,"relation":"QUALIFIES"}]}]}"""
    private fun check(old: Story, discovery: Discovery, compare: Boolean = false,
        complete: suspend (String, String) -> String = { _, _ -> error("Unexpected extra request") }): StoryUpdate =
        runBlocking { checkDevelopments(old, compare, discovery, complete, {}, now = { 42 }) }

    private fun publisherOnly(body: String = html, address: String = seed.url) =
        Discovery({ error("Unexpected search") }, { _, _ -> error("Unexpected model call") }, { address to body })

    @Test fun originalOnlyStoresNewTextAndKeepsPriorComparisonSeparate() {
        val old = previous.copy(sources = listOf(ArticleText.extract(news, report)),
            claims = listOf(Claim(0, listOf(Evidence(0, 1, Relation.QUALIFIES)))))
        val update = check(old, publisherOnly())
        assertTrue(update.archive)
        assertEquals(revised, update.story.seed)
        assertFalse(update.story.hasComparison)
        assertTrue(update.story.followed && update.story.unread)
        assertEquals(42L, update.story.savedAt)
        assertEquals(42L, update.story.checkedAt)
        assertEquals(1, evolution(listOf(old, update.story)).revisions.size)
        val repeated = check(update.story.copy(savedAt = 11), publisherOnly())
        assertFalse(repeated.archive)
        assertEquals(11L, repeated.story.savedAt)
        assertTrue(repeated.story.unread)
    }

    @Test fun unchangedTextDoesNotDetachAnalysisOrFlagChanges() {
        val old = previous.copy(seed = revised, claims = listOf(Claim(0, emptyList())))
        val update = check(old, publisherOnly())
        assertFalse(update.archive)
        assertEquals(old.copy(checkedAt = 42), update.story)
    }

    @Test fun pastedTextStaysLocalUnlessTheReaderChoosesComparison() {
        val pasted = previous.copy(seed = seed.copy(pasted = true))
        val discovery = Discovery({ query ->
            assertFalse(query.contains("/cidade/"))
            listOf(news)
        }, { _, _ -> match }, { url -> assertEquals(news, url); url to report })
        assertThrows(IllegalArgumentException::class.java) { check(pasted, discovery) }
        val update = check(pasted, discovery, compare = true)
        assertTrue(update.archive)
        assertEquals(pasted.seed, update.story.seed)
        assertEquals(news, update.story.sources.single().url)
        assertEquals(Relation.QUALIFIES, update.story.claims.single().evidence.single().relation)
    }

    @Test fun refreshRevisitsPriorMatchesAndExcludesBlockedBrazilianReports() {
        val old = previous.copy(sources = listOf(ArticleText.extract(news, report)),
            perspectives = Perspectives(emptyList(), emptyList(), emptyList(), emptyList()))
        val discovery = Discovery({ query ->
            assertTrue("atualizações" in query)
            listOf("https://www1.folha.uol.com.br/story")
        }, { _, input ->
            assertTrue("city council" in input)
            assertFalse("Private" in input)
            match
        }, { url -> url to when (url) {
            seed.url -> html
            news -> report
            else -> "<h1>Private</h1>Exclusivo para assinantes"
        } })
        var extra = 0
        val update = check(old, discovery, true) { _, _ ->
            extra++
            """{"frames":[{"articleIndex":-1,"sentenceIndex":0,"angle":"ECONOMIC"}]}"""
        }
        assertEquals(1, extra)
        assertTrue(update.archive)
        assertEquals(news, update.story.sources.single().url)
        assertEquals(Angle.ECONOMIC, update.story.perspectives!!.frames.single().angle)
        assertEquals(0, update.story.claims.single().evidence.single().articleIndex)
        val unchanged = check(update.story, discovery, true)
        assertFalse(unchanged.archive)
        assertEquals(update.story.perspectives, unchanged.story.perspectives)
        val partial = check(old, discovery, true) { _, _ -> throw IOException("Unavailable") }
        assertNull(partial.story.perspectives)
        assertTrue("Revisions" in partial.message)
        assertThrows(CancellationException::class.java) {
            check(old, discovery, true) { _, _ -> throw CancellationException() }
        }
    }

    @Test fun unavailableRedirectedAndIncompleteCoverageCannotOverwritePreviousEvidence() {
        assertThrows(IOException::class.java) { check(previous, publisherOnly("Assine para continuar lendo")) }
        assertThrows(IOException::class.java) { check(previous, publisherOnly(address = news)) }
        val none = Discovery({ emptyList() }, { _, _ -> error("No passages") }, { it to html })
        assertThrows(IOException::class.java) { check(previous, none, true) }
        val old = previous.copy(claims = listOf(Claim(0, emptyList())))
        assertEquals(old, recordRead(old, seed.copy(restricted = true, sentences = emptyList()), 12).story)
        val failed = old.recordComparison(Story(seed), 12)
        assertEquals(old.claims, failed.story.claims)
        assertTrue(failed.story.followed)
        assertFalse(failed.archive)
        assertNull(failed.story.checkedAt)
    }

    @Test fun manualRereadAndComparisonPreserveFollowingAndArchiveRealEdits() {
        val updated = recordRead(previous, revised, 55)
        assertTrue(updated.archive)
        assertTrue(updated.story.followed && updated.story.unread)
        val first = previous.recordComparison(Story(seed, listOf(revised.copy(url = news))), 20)
        assertTrue(first.story.followed)
        assertTrue(first.archive)
        val next = first.story.recordComparison(Story(seed, listOf(revised.copy(url = news, title = "Updated"))), 30)
        assertTrue(next.archive && next.story.unread)
        assertEquals(30L, next.story.savedAt)
        val legacy = previous.copy(savedAt = null)
        assertNull(recordRead(legacy, legacy.seed, 55).story.savedAt)
    }

    @Test fun partialAndReorderedResultsKeepPreviousSourcesAndPerspectives() {
        val a = revised.copy(url = news)
        val b = revised.copy(url = "https://example.org/story")
        val analysis = Perspectives(listOf(HeadlineFocus(0, "verba", Angle.ECONOMIC)), emptyList(), emptyList(), emptyList())
        val old = previous.copy(sources = listOf(a, b), perspectives = analysis, claims = listOf(Claim(0, emptyList())))
        for (reports in listOf(listOf(a), listOf(b, a))) {
            val update = old.recordComparison(old.copy(sources = reports, perspectives = null), 123)
            assertFalse(update.archive)
            assertEquals(old.sources, update.story.sources)
            assertEquals(analysis, update.story.perspectives)
            assertFalse(update.story.unread)
        }
    }

    @Test fun publisherDatesExcludeUnrelatedTimesAndKeepExplicitPublicationMetadata() {
        val content = report
        assertEquals("", ArticleText.extract(news, "<time datetime='2030-08-30'>Next vote</time>$content").publishedAt)
        assertEquals("2025-03-14", ArticleText.extract(news,
            "<time itemprop='dateModified' datetime='2025-04-01'></time><time itemprop='datePublished' datetime='2025-03-14'></time>$content").publishedAt)
        assertEquals("2025-06-10 12:00 UTC", revised.publicationLabel(1750000000000))
    }
}
