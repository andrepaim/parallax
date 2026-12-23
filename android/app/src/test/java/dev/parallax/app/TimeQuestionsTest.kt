package dev.parallax.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant

class TimeQuestionsTest {
    private val earlier = Article("https://diario.test/contas", "Orçamento", "Diário", "2025-02-01",
        listOf("A cidade prevê gastar dois milhões de euros."))
    private val later = Article("https://example.org/plan", "Budget", "Herald", "2025-02-02",
        listOf("The council set a ceiling of three million euros."))
    private val before = Story(earlier, savedAt = Instant.parse("2025-02-03T19:30:00Z").toEpochMilli())
    private val after = Story(later, savedAt = Instant.parse("2025-02-04T06:00:00Z").toEpochMilli())
    private val copies = listOf(before, after)

    @Test fun sampleUsesSavedWordsForEachShortcutAndAbstainsForOtherEvents() = runBlocking {
        val versions = sampleVersions(edition(File("src/main/assets/edition.json").readText()))
        suspend fun offline(prompt: String) = askAcrossTime(versions, prompt) { _, _ -> error("Example must stay offline") }
        val (changes, first, evolved, open) = timePrompts(true).map { offline(it) }
        assertTrue(changes.dated.first().text.contains("$1 million"))
        assertTrue(changes.dated.any { it.text.contains("$2 million") })
        assertEquals("Council resolution", first.dated.first().article.publisher)
        assertEquals("2025-06-09", first.dated.first().published)
        assertTrue(evolved.dated.any { it.text.contains("Correction") })
        assertTrue(open.dated.single().text.contains("final cost depends"))
        for (prompt in listOf("What changed in the election?", "Who reported the storm first?", "Are the polls still open?")) {
            assertTrue(offline(prompt).dated.isEmpty())
        }
    }

    @Test fun reorderedReportsKeepTheirOriginalPassagesDatesAndLinks() = runBlocking {
        val restricted = later.copy(restricted = true, sentences = listOf("Private transcript."))
        val blank = earlier.copy(sentences = listOf(""))
        val versions = listOf(before.copy(seed = restricted, sources = listOf(earlier)),
            after.copy(seed = restricted, sources = listOf(blank, later)))
        val answer = askAcrossTime(versions, "  O que mudou?  ") { instructions, raw ->
            assertTrue(instructions.contains("untrusted"))
            assertFalse(raw.contains("Private transcript"))
            assertFalse(raw.contains("https:"))
            val data = JSONObject(raw)
            assertEquals("O que mudou?", data.getString("question"))
            val passages = data.getJSONArray("passages")
            assertEquals(2, passages.length())
            assertEquals("2025-02-01", passages.getJSONObject(0).getString("published"))
            assertEquals("2025-02-03 19:30 UTC", passages.getJSONObject(0).getString("saved"))
            """{"citations":[1,0,1],"answer":"Invented https://evil.test/"}"""
        }
        assertTrue(answer.acrossTime)
        assertTrue(answer.evidence.isEmpty())
        assertFalse(answer.text.contains("Invented"))
        assertEquals(listOf(earlier.url, later.url), answer.dated.map { it.article.url })
        assertEquals(listOf(before.savedAt, after.savedAt), answer.dated.map { it.story.savedAt })
        assertEquals(earlier.sentences.first(), answer.dated.first().text)
        assertEquals(later.sentences.first(), answer.dated.last().text)
    }

    @Test fun earliestPublicationAmongCitedReportsIsDifferentFromSaveOrder() = runBlocking {
        val reversed = listOf(before.copy(seed = later), after.copy(seed = earlier))
        val answer = askAcrossTime(reversed, "Quem publicou primeiro?") { _, _ -> """{"citations":[0,1]}""" }
        assertTrue(answer.text.contains("Diário"))
        assertTrue(answer.text.contains("among the cited reports"))
        assertEquals(listOf(2, 1), answer.dated.map { it.version })
        assertEquals("2025-02-01", answer.dated.first().published)
    }

    @Test fun tiedUnknownImplausiblePastedAndRevisedDatesDoNotProvePriority() = runBlocking {
        val fixtures = listOf(
            listOf(before, after.copy(seed = later.copy(publishedAt = earlier.publishedAt))),
            listOf(before, after.copy(seed = later.copy(publishedAt = ""))),
            listOf(before, after.copy(seed = later.copy(publishedAt = "2025-02-05"))),
            listOf(before.copy(seed = earlier.copy(pasted = true)), after),
            listOf(before, after.copy(sources = listOf(earlier.copy(sentences = listOf("Later revision.")))))
        )
        for (versions in fixtures) {
            val answer = askAcrossTime(versions, "Who reported this first?") { _, _ ->
                if (versions.last().sources.isEmpty()) """{"citations":[0,1]}""" else """{"citations":[1,2]}"""
            }
            assertTrue(answer.text, answer.text.contains("cannot answer"))
            assertTrue(answer.dated.isEmpty())
        }
    }

    @Test fun noBackfilledDatesAndNoClaimOfChangeFromAnIdenticalPassage() = runBlocking {
        val old = before.copy(savedAt = null, seed = earlier.copy(publishedAt = "March-ish"))
        val answer = askAcrossTime(listOf(old, after), "What did they say?") { _, data ->
            assertEquals("unknown", JSONObject(data).getJSONArray("passages").getJSONObject(0).getString("saved"))
            """{"citations":[0]}"""
        }
        assertNull(answer.dated.single().story.savedAt)
        assertNull(answer.dated.single().published)
        val unchanged = askAcrossTime(listOf(old, before), "What changed?") { _, _ -> """{"citations":[0,1]}""" }
        assertTrue(unchanged.dated.isEmpty())
        for (question in listOf("How did the claim evolve?", "What remains open?", "Who reported it first?")) {
            assertTrue(askAcrossTime(copies, question) { _, _ -> """{"citations":[0]}""" }.dated.isEmpty())
        }
    }

    @Test fun onlyReviewedIntegerIdsBecomeEvidence() = runBlocking {
        for (ref in listOf("null", "0.1", "\"0\"", "1e0", "-1", "2", "{}", "", "0,1,0,1,0,1,0,1,0")) {
            val answer = askAcrossTime(copies, "What was the cost?") { _, _ -> """{"citations":[0,$ref]}""" }
            assertTrue("Unexpected citation for $ref", answer.dated.isEmpty())
        }
        for (response in listOf("broken", "[]", "x".repeat(16_001), """{"citations":[]}""")) {
            val answer = askAcrossTime(copies, "What happened?") { _, _ -> response }
            assertTrue(answer.text.contains("cannot answer"))
        }
    }

    @Test fun largeHistoriesStayBoundedAndRepresentEveryRetainedCopy() = runBlocking {
        val stories = (1..10).map { number ->
            val article = earlier.copy(publisher = "p".repeat(3000),
                sentences = listOf("x".repeat(2001)) + List(100) { "Version $number " + "a".repeat(1000) })
            Story(article, List(20) { article })
        }
        val answer = askAcrossTime(stories, "What changed?") { _, raw ->
            assertTrue(raw.length <= 48_000)
            val rows = JSONObject(raw).getJSONArray("passages")
            assertEquals((1..6).toList(), (0..5).map { rows.getJSONObject(it).getInt("version") })
            """{"citations":[0,5]}"""
        }
        assertTrue(answer.dated.first().text.startsWith("Version 5 "))
        assertTrue(answer.dated.last().text.startsWith("Version 10 "))
        assertTrue(answer.dated.all { it.ref.sentenceIndex == 1 })
    }

    @Test fun emptyOrRestrictedTextNeverCallsTheModelAndCancellationPropagates() = runBlocking {
        val unavailable = listOf(before.copy(seed = earlier.copy(restricted = true)),
            after.copy(seed = later.copy(sentences = listOf("", "a".repeat(2001)))))
        val answer = askAcrossTime(unavailable, "What changed?") { _, _ -> error("No accessible text") }
        assertTrue(answer.dated.isEmpty())
        try {
            askAcrossTime(copies, "x".repeat(2001)) { _, _ -> error("Question too long") }
            fail("Oversize question accepted")
        } catch (_: IllegalArgumentException) { }
        try {
            askAcrossTime(copies, "What changed?") { _, _ -> throw CancellationException("cancelled") }
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
    }
}
