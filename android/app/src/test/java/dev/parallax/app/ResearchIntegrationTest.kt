package dev.parallax.app

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResearchIntegrationTest {
    private val news = Article("https://news.test/article", "The budget", "news.test", "2025-07-12",
        listOf("The pilot will cost two million.", "It starts in July."))
    private val council = Article("https://city.test/vote", "Resolution", "city.test", "2025-06-30",
        listOf("The City Council adopts this resolution.", "Funding cannot exceed two million.", "Service begins in July."))
    private val cap = DocumentMatch(0, 1, Relation.QUALIFIES)
    private val start = DocumentMatch(1, 2, Relation.AGREES)
    private val record = PrimaryRecord(council, RecordKind.LEGISLATION, listOf(cap), 0)
    private val lead = SourceLead("https://city.test/budget.pdf", "Unreadable")
    private val research = DocumentResearch(listOf(record), listOf(lead))
    private val story = Story(news, documents = research, profiles = listOf(PublisherProfile(news.publisher, emptyList())),
        followed = true, savedAt = 100)

    @Test fun researchSurvivesSerializationAndOnlyAppliesToTheSameOriginal() {
        val legacy = decodeStory(encodeStory(Story(news)))
        assertNull(legacy.documents)
        assertNull(legacy.profiles)
        assertEquals(story, decodeStory(encodeStory(story)))
        val result = story.recordComparison(Story(news, sources = listOf(council)), 200)
        assertEquals(research, result.story.documents)
        assertEquals(story.profiles, result.story.profiles)
        assertTrue(result.story.followed)
        val revision = recordRead(story, news.copy(sentences = listOf("Revised.")), 300)
        assertTrue(revision.archive)
        assertNull(revision.story.documents)
        assertEquals(story.profiles, revision.story.profiles)
        assertEquals(research, story.documents)
    }

    @Test fun newSearchPreservesOtherClaimsButNeverMixesDifferentEditionsOrDuplicatesLeads() {
        val second = record.copy(matches = listOf(start))
        val updated = story.addDocuments(DocumentResearch(listOf(second), listOf(lead, lead.copy(url = council.url))))
        assertEquals(listOf(lead), updated.documents!!.leads)
        assertEquals(cap, updated.documentsFor(0).single().second)
        assertEquals(start, updated.documentsFor(1).single().second)
        assertEquals(updated, updated.addDocuments(DocumentResearch(emptyList(), emptyList())))
        val changed = second.copy(article = council.copy(sentences = council.sentences.map { "Updated: $it" }))
        val revised = updated.addDocuments(DocumentResearch(listOf(changed), emptyList()))
        assertTrue(revised.documentsFor(0).isEmpty())
        assertEquals(changed, revised.documentsFor(1).single().first)
    }

    @Test fun aComparedRecordKeepsItsIndexEvenWhenTheExtractIsShorter() {
        val full = council.copy(sentences = council.sentences + "Appendix.")
        val compared = story.copy(sources = listOf(news.copy(url = "https://other.test"), full))
        assertEquals(compared.sources, compared.questionSources())
        assertEquals(record, compared.recordFor(full))
        assertNull(compared.recordFor(full.copy(sentences = listOf("Another vote."))))
    }

    @Test fun askIncludesLateRecordMatchesWithoutRestrictedTextOrUnverifiedLinks() = runBlocking {
        val late = record.copy(article = council.copy(sentences = List(81) { "Background." } + "Limite de dois milhões."),
            matches = listOf(cap.copy(sentenceIndex = 81)))
        val restricted = council.copy(url = "https://private.test", restricted = true, sentences = listOf("Hidden text"))
        val saved = story.copy(sources = listOf(restricted), documents = research.copy(records = listOf(late)))
        val answer = Questions { _, input ->
            assertFalse(input.contains("Hidden text"))
            assertFalse(input.contains("budget.pdf"))
            val document = JSONObject(input).getJSONArray("articles").getJSONObject(1)
            assertEquals("LEGISLATION", document.getString("recordKind"))
            assertEquals(1, document.getInt("articleIndex"))
            assertEquals(81, document.getJSONArray("sentences").getJSONObject(0).getInt("sentenceIndex"))
            """{"citations":[{"articleIndex":1,"sentenceIndex":81}]}"""
        }.ask(saved, "Qual é o limite?")
        assertTrue(answer.text.contains("Limite de dois milhões."))
        assertEquals(1, answer.evidence.single().articleIndex)
        assertTrue(Questions { _, _ -> """{"citations":[{"articleIndex":1,"sentenceIndex":80}]}""" }
            .ask(saved, "Qual é o limite?").evidence.isEmpty())
    }
}
