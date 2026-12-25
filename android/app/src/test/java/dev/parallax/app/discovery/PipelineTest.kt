package dev.parallax.app.discovery

import dev.parallax.app.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
        assertTrue(saved.notes.any { "duplicated" in it && "wire.example" in it && "local.example" in it })
        assertFalse(saved.notes.any { "independent" in it })
        assertTrue(saved.notes.any { "Blocked" in it })
        assertEquals(Relation.QUALIFIES, saved.claims.single().evidence.single().relation)
        val answer = Questions { _, _ -> """{"citations":[{"articleIndex":0,"sentenceIndex":1}]}""" }.ask(saved, "What is the limit?")
        assertTrue(answer.text.contains("Spending is capped at three million dollars."))
        assertEquals(0, answer.evidence.single().articleIndex)
    }

    @Test fun overlapRequiresARetainedSourceAndRedirectsCannotDuplicateIt() = runBlocking {
        val links = listOf(news, "https://wire.example/story", "https://mirror.example/page")
        val fetch: suspend (String) -> Pair<String, String> = { url ->
            (if ("mirror" in url) news else url) to html
        }
        val offTopic = Discovery({ links }, { _, _ -> """{"matches":[],"claims":[]}""" }, fetch)
        assertTrue(offTopic.compare(seed, emptyList()) {}.relatedReports.isNullOrEmpty())
        val matched = Discovery({ links }, { _, _ -> comparison }, fetch)
        val copy = matched.compare(seed, emptyList()) {}.relatedReports!!.single()
        assertEquals(news, copy.overlaps)
        assertEquals(RelatedReason.OVERLAP, copy.reason)
    }

    @Test fun restrictedReferenceRetainsSamePublisherRedirectWithoutClaimSupport() = runBlocking {
        val redirect = Discovery({ listOf(news) }, { _, _ -> error("unexpected") },
            { "https://paper.example/other" to html })
        val saved = redirect.compare(seed.copy(restricted = true, sentences = emptyList()), emptyList()) {}
        assertEquals(RelatedReason.SAME_PUBLISHER, saved.relatedReports!!.single().reason)
        assertTrue(saved.claims.isEmpty())
    }

    @Test fun suppliedUrlsSkipSearchAndBlockedSourcesSkipComparison() = runBlocking {
        val service = Discovery({ error("Unexpected search") }, { _, _ -> error("No passage available") },
            { throw IOException("Blocked") })
        val result = service.compare(seed, listOf(news)) {}
        assertTrue(result.claims.isEmpty())
        assertTrue(result.notes.any { "Blocked" in it })
    }

    @Test fun accessResponsesRecoverWithoutReadingBodyOrSearchingWithoutAHeadline() = runBlocking {
        for (status in listOf(401, 402, 403, 404, 410, 429, 500)) {
            val service = Discovery({ error("Unexpected search") }, { _, _ -> error("Unexpected comparison") }, {
                PublicWeb.checkStatus(status)
                it to html
            })
            if (status in 401..403) {
                val article = service.read(seed.url)
                assertTrue(article.restricted)
                assertTrue(article.title.isEmpty())
                assertTrue(article.sentences.isEmpty())
                assertEquals(seed.url, article.url)
                try { service.compare(article, emptyList()) {}; fail("Missing headline accepted") }
                catch (error: IOException) { assertTrue("headline" in error.message.orEmpty()) }
            } else {
                try { service.read(seed.url); fail("Recovered HTTP $status") }
                catch (error: IOException) { assertFalse(error is PublicWeb.AccessBlocked) }
            }
        }
    }

    @Test fun restrictedSearchAndComparisonNeverSendOriginalPathQueryBodyOrBlockedCandidates() = runBlocking {
        val restricted = seed.copy(url = "https://paper.example/private-path?key=private-key#private-anchor",
            restricted = true, description = "Repair vote at city hall.", sentences = listOf("private-body"))
        val service = Discovery({ query ->
            assertTrue(query.length <= 500)
            assertTrue(seed.title in query)
            assertTrue(seed.publisher in query)
            assertTrue("Repair vote" in query)
            assertFalse("private-" in query)
            listOf("https://blocked.example/report", news)
        }, { instructions, payload ->
            assertTrue("unavailable" in instructions)
            assertFalse("private-" in payload)
            assertFalse("blocked.example" in payload)
            val original = JSONObject(payload).getJSONObject("seed")
            assertFalse(original.has("sentences"))
            assertEquals(restricted.description, original.getString("description"))
            """{"matches":[{"sourceIndex":0,"exactEvent":true,"independent":true,"sourceSentence":0}]}"""
        }, { it to if ("blocked" in it) "<h1>private-title</h1>Subscribe to continue reading" else html })
        val story = decodeStory(encodeStory(service.compare(restricted, emptyList()) {}))
        assertTrue(story.seed.sentences.isEmpty())
        assertEquals(news, story.sources.single().url)
        assertEquals(listOf(Detail(0, 0)), story.overviewEvidence)
        assertTrue(story.notes.any { "blocked.example" in it })
    }

    @Test fun restrictedSeedWithoutAccessibleCandidatesReportsLimitsAndSkipsModel() = runBlocking {
        val service = Discovery({ error("Unexpected search") }, { _, _ -> error("No passages") },
            { throw PublicWeb.AccessBlocked() })
        val story = service.compare(seed.copy(restricted = true, sentences = emptyList()), listOf(news)) {}
        assertFalse(story.hasComparison)
        assertTrue(story.sources.isEmpty())
        assertTrue(story.notes.any { "No accessible" in it })
        assertTrue(story.notes.any { "unavailable" in it })
    }
}
