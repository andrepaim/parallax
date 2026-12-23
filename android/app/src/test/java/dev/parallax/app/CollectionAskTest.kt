package dev.parallax.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CollectionAskTest {
    private val early = Article("https://first.test/route", "Bus route", "Herald", "2025-03-01",
        listOf("The council forecasts 14,000 rides."))
    private val late = Article("https://second.test/cidade", "A cidade", "Diário", "2025-04-07",
        listOf("A previsão caiu para 12 mil viagens."))
    private val stories = listOf(Story(late), Story(early))

    @Test fun chronologyUsesExactDatedCopiesInEitherLanguage() = runBlocking {
        val question = "  O que mudou? "
        val review = reviewCollection(stories, question)
        val answer = askCollection(stories, question) { instructions, input ->
            assertTrue(instructions.contains("untrusted"))
            assertEquals(review.input, input)
            assertFalse(input.contains("https:"))
            assertEquals("O que mudou?", JSONObject(input).getString("question"))
            """{"citations":[0,1,0]}"""
        }
        assertEquals(listOf(early, late), answer.citations.map { it.article })
        assertEquals(listOf(1, 0), answer.citations.map { it.storyIndex })
        assertEquals(listOf("2025-03-01", "2025-04-07"), answer.citations.map { it.published })
        assertEquals(late.sentences.first(), answer.citations.last().text)
        assertSame(stories.first(), answer.citations.last().story)
    }

    @Test fun docsIncludeLatePdfPagesAndMatchedRecordsWithoutPrivateMetadata() = runBlocking {
        val cover = early.copy(restricted = true, sentences = listOf("Secret extract."))
        val pdf = Article("", "private.pdf", "Private filename", "",
            List(110) { "Appendix $it." } + "O orçamento tem um limite.", pageNumbers = List(110) { 2 } + 19)
        val original = early.copy(url = "https://record.test/1", sentences = List(100) { "Section $it." } + "Legislative cap.")
        val records = listOf(PrimaryRecord(pdf, RecordKind.IMPORTED_PDF, emptyList()),
            PrimaryRecord(original, RecordKind.LEGISLATION, listOf(DocumentMatch(0, 100, Relation.QUALIFIES))))
        val story = Story(cover, summary = "Private summary", documents = DocumentResearch(records,
            listOf(SourceLead("https://lead.test", "Private lead"))))
        val answer = askCollection(listOf(story), "Qual o orcamento?") { _, input ->
            for (excluded in listOf("Secret", "Private", "private.pdf", "https:")) assertFalse(input.contains(excluded))
            val rows = JSONObject(input).getJSONArray("passages")
            assertEquals("IMPORTED_PDF", rows.getJSONObject(0).getString("kind"))
            assertEquals("Page 19", rows.getJSONObject(0).getString("page"))
            assertEquals("LEGISLATION", rows.getJSONObject(1).getString("kind"))
            """{"citations":[0,1]}"""
        }
        assertEquals("Page 19", answer.citations.first().page)
        assertEquals(110, answer.citations.first().sentenceIndex)
        assertEquals(100, answer.citations.last().sentenceIndex)
        assertEquals("Legislative cap.", answer.citations.last().text)
    }

    @Test fun budgetRotatesAmongAllStoriesAndRanksLaterMatchesBeforeFilling() = runBlocking {
        val large = (1..40).map { i ->
            val text = List(20) { "Story $i version $it " + "a".repeat(900) }
            Story(early.copy(sentences = text), sources = listOf(late.copy(sentences = text)))
        }
        val review = reviewCollection(large, "What was reported?")
        assertTrue(review.input.length <= 48_000)
        assertEquals(large.indices.toList(), review.passages.take(40).map { it.storyIndex })
        val overflow = reviewCollection(large + large + Story(late), "Previsao?")
        assertTrue(overflow.input.length <= 48_000)
        assertEquals(late, overflow.passages.first().article)
    }

    @Test fun malformedOrUnsupportedResponsesNeverBecomeAnswers() = runBlocking {
        val invalid = listOf("null", "0.1", "1e0", "\"0\"", "false", "{\"id\":0}", "-1", "2", "0,0,0,0,0,0,0,1")
            .map { """{"citations":[0,$it]}""" } + listOf(
                "broken", "x".repeat(16_001), "{}", """{"citations":[]}""", """{"citations":[0]} invented""",
                """{"citations":[0],"answer":"Made up"}""", """{"citations":[0],"citations":[1]}""")
        for (response in invalid) {
            val answer = askCollection(stories, "Who won?") { _, _ -> response }
            assertTrue(response.take(100), answer.citations.isEmpty())
        }
    }

    @Test fun requiresDistinctSourcesForDisagreementAndDatesForEvolution() = runBlocking {
        suspend fun answer(copies: List<Story>, question: String) =
            askCollection(copies, question) { _, _ -> """{"citations":[0,1]}""" }.citations
        assertEquals(2, answer(stories, "Where do publishers disagree?").size)
        val shared = Story(early.copy(publisher = late.publisher))
        assertTrue(answer(listOf(stories.first(), shared), "Where do publishers disagree?").isEmpty())
        assertTrue(answer(stories, "What changed in the last three months?").isEmpty())
        assertTrue(answer(stories, "O que mudou nos últimos 3 meses?").isEmpty())
        val same = Story(early.copy(sentences = early.sentences + "The estimate is disputed."))
        assertTrue(answer(listOf(same), "Where do publishers disagree?").isEmpty())
        assertTrue(answer(listOf(Story(late.copy(publishedAt = "unknown")), Story(early)), "What changed?").isEmpty())
        assertTrue(answer(listOf(Story(late.copy(sentences = early.sentences)), Story(early)), "O que mudou?").isEmpty())
    }

    @Test fun skipsUnavailableDataAndPropagatesCancellation() = runBlocking {
        val unreadable = listOf(Story(early.copy(restricted = true)), Story(late.copy(sentences = listOf("", "x".repeat(2001)))),
            Story(early, demo = true))
        assertTrue(askCollection(unreadable, "What happened?") { _, _ -> error("No eligible text") }.citations.isEmpty())
        for (question in listOf("", "x".repeat(2001))) {
            try {
                askCollection(stories, question) { _, _ -> error("Invalid question") }
                fail("Should reject input")
            } catch (_: IllegalArgumentException) { }
        }
        try {
            askCollection(stories, "Why?") { _, _ -> throw CancellationException() }
            fail("Cancellation swallowed")
        } catch (_: CancellationException) { }
    }
}
