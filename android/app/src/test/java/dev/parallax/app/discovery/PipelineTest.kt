package dev.parallax.app.discovery

import dev.parallax.app.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PipelineTest {
    private val seed = Article("https://paper.example/s", "Council approves bridge repairs", "paper.example", "2026-10-10",
        listOf("The council voted to repair the bridge.", "The project will cost three million dollars."))
    private val news = "https://local.example/bridge"
    private val html = """<h1>Bridge repairs approved</h1><article>
        <p>At a meeting on October 10, the council approved funding to fix the bridge over the river.</p>
        <p>Spending is capped at three million dollars.</p>
        <p>When construction begins next spring, people who normally cycle or walk across the river can use the old bridge further upstream.</p></article>"""
    private val comparison = """{"matches":[{"sourceIndex":0,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}],"claims":[{"seedSentence":1,"evidence":[{"sourceIndex":0,"sentenceIndex":1,"relation":"QUALIFIES"}]}]}"""

    @Test fun discoveryThroughSavedQuestionPreservesOnlyRetrievedSentences() = runBlocking {
        val service = Discovery({ listOf(seed.url, news, news, "https://wire.example/story", "https://blocked.example/") },
            { _, payload ->
                assertTrue(payload.contains("Spending is capped"))
                assertFalse(payload.contains("wire.example"))
                comparison
            }, { if (it.contains("blocked")) throw IOException("Blocked") else it to html })
        val saved = decodeStory(encodeStory(service.compare(seed, emptyList()) {}))
        assertEquals(news, saved.sources.single().url)
        assertTrue(saved.notes.any { "duplicated" in it })
        assertTrue(saved.notes.any { "Blocked" in it })
        assertEquals(Relation.QUALIFIES, saved.claims.single().evidence.single().relation)
        val answer = Questions { _, _ -> """{"citations":[{"articleIndex":0,"sentenceIndex":1}]}""" }.ask(saved, "What is the limit?")
        assertTrue(answer.text.contains("Spending is capped at three million dollars."))
        assertEquals(0, answer.evidence.single().articleIndex)
    }

    @Test fun suppliedUrlsSkipSearchAndBlockedSourcesSkipComparison() = runBlocking {
        val service = Discovery({ error("Unexpected search") }, { _, _ -> error("No passage available") },
            { throw IOException("Blocked") })
        val result = service.compare(seed, listOf(news)) {}
        assertTrue(result.claims.isEmpty())
        assertTrue(result.notes.any { "Blocked" in it })
    }
}
