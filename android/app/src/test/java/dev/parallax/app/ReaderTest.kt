package dev.parallax.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ReaderTest {
    private val demo get() = edition(File("src/main/assets/edition.json").readText())

    @Test fun sharedStoryMatchesContract() {
        assertEquals("https://publisher.org/a", sharedLink("Here's a story\nhttps://publisher.org/a."))
        assertNull(sharedLink("content://app/private"))
        assertNull(sharedLink("Read this later"))
    }

    @Test fun editionRetainsTheMissingPassage() {
        assertEquals(3, demo.claims.size)
        val cost = demo.claims[1].evidence[2]
        assertTrue(demo.sources[cost.articleIndex].sentences[cost.sentenceIndex!!].contains("up to"))
        assertNull(demo.claims[2].evidence[1].sentenceIndex)
        assertEquals(Relation.NOT_FOUND, demo.claims[2].evidence[1].relation)
    }

    @Test fun updatedArticleKeepsTheEvidenceAndItsOriginalSentences() {
        val saved = demo.copy(seed = demo.seed.copy(url = "https://example.org/story"), demo = false)
        val revised = saved.seed.copy(sentences = listOf("Correction.") + saved.seed.sentences)
        val shown = storyForRead(revised, listOf(saved))
        assertEquals(saved.claims, shown.claims)
        assertEquals(saved.seed, shown.seed)
        assertTrue(shown.notes.first().contains("changed"))
        assertEquals(revised, storyForRead(revised, listOf(Story(saved.seed))).seed)
    }

    @Test fun historyRoundTripsLinksAndEvidence() {
        val article = demo.copy(seed = demo.seed.copy(url = "https://news.example"), demo = false)
        assertEquals(article, decodeStory(encodeStory(article)))
    }

    @Test fun legacyHistoryPreservesPassagesWithoutNewAnnotations() {
        val old = """{"seed":{"url":"https://example.org/a","title":"Old","publisher":"Example","publishedAt":"","sentences":["Saved article."],"pasted":false},"sources":[],"claims":[],"summary":"","notes":[],"demo":false}"""
        val loaded = decodeStory(old)
        assertFalse(loaded.seed.restricted)
        assertFalse(loaded.hasComparison)
        assertNull(loaded.entities)
        assertEquals("Saved article.", loaded.seed.sentences.single())
    }

    @Test fun savedRestrictedCoverageSurvivesAChangeOfAccess() {
        val seed = demo.seed.copy(url = "https://example.org/news", restricted = true, sentences = emptyList())
        val saved = Story(seed, demo.sources, overviewEvidence = listOf(Detail(1, 0)))
        val reopened = decodeStory(encodeStory(storyForRead(seed.copy(restricted = false,
            sentences = listOf("Now available.")), listOf(saved))))
        assertEquals(saved.overviewEvidence, reopened.overviewEvidence)
        assertEquals(saved.sources, reopened.sources)
        assertTrue(reopened.seed.restricted)
        assertTrue(reopened.notes.first().contains("changed"))
    }

    @Test fun additionsAloneCannotReplaceAnExistingClaimComparison() {
        val previous = demo.copy(demo = false)
        val retry = previous.copy(claims = emptyList(), sources = previous.sources.reversed(), additions = listOf(Detail(0, 0)))
        val saved = decodeStory(encodeStory(comparisonForSave(previous, retry)))
        assertEquals(previous.claims, saved.claims)
        assertEquals(previous.sources, saved.sources)
        assertEquals(previous.additions, saved.additions)
        assertTrue(saved.notes.first().startsWith("Kept"))
        assertEquals(retry, comparisonForSave(Story(previous.seed), retry))
    }
}
