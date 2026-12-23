package dev.parallax.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private val article = Article("https://journal.example/city", "Trânsito municipal", "journal.example", "2025-06-23",
        listOf("A cidade anunciou uma nova linha de ônibus.", "O projeto vai custar dois milhões de reais.", "A votação ocorre em julho."))
    private val report = Article("https://herald.example/story", "Budget", "Herald", "2025-06-24",
        listOf("The council approved spending of one million reais."))
    private val pdf = PrimaryRecord(Article("", "Private filename.pdf", "Imported PDF", "",
        List(90) { "Page content $it." } + "The bus authorization restricts reimbursements.", pageNumbers = (1..91).toList()),
        RecordKind.IMPORTED_PDF, emptyList())
    private val story = Story(article, listOf(report), listOf(Claim(1, listOf(Evidence(0, 0, Relation.DISAGREES)))),
        documents = DocumentResearch(listOf(pdf), emptyList()))
    private val mark = ReadingMark(true, listOf("Orçamento"), 42, setOf(7))

    @Test fun portugueseClaimMatchesAcrossCombinedFiltersAndHasContext() {
        val query = LibraryQuery("DOIS milhoes", 7, "JOURNAL", "Português", "2025-06-23", "2025-06-23", EvidenceFilter.DISPUTED)
        val match = story.searchHits(query, mark, true).single()
        assertEquals("Claim", match.kind)
        assertEquals(article.sentences[0], match.before)
        assertEquals(article.sentences[2], match.after)
        assertTrue(match.older)
        for (other in listOf(query.copy(shelf = 8), query.copy(from = "2025-06-24"),
            query.copy(publisher = "different"), query.copy(language = "English"),
            query.copy(evidence = EvidenceFilter.DIRECT))) {
            assertFalse(story.searchHits(other, mark, false).any())
        }
        assertNotNull(query.copy(from = "2025-02-29").dateError())
        assertNotNull(query.copy(from = "2025-06-24").dateError())
        assertNull(query.dateError())
    }

    @Test fun matchingReportsAndTagsKeepSourceIdentityAndExcludeRestrictedBodies() {
        val hit = story.searchHits(LibraryQuery("approved", language = "English"), mark, false).single()
        assertEquals(report.url, hit.sourceUrl)
        assertEquals("Report", hit.kind)
        assertTrue(story.searchHits(LibraryQuery("orcamento"), mark, false).any())
        assertFalse(story.copy(sources = listOf(report.copy(restricted = true)))
            .searchHits(LibraryQuery("approved"), mark, false).any())
        assertEquals(listOf("Saúde", "Budget"), "Saúde, saude, Budget, ,".tagList())
    }

    @Test fun searchAndAskReachLateImportedPagesWithoutSharingFileName() = runBlocking {
        val match = story.searchHits(LibraryQuery("reimbursements", evidence = EvidenceFilter.PDF), mark, false).single()
        assertEquals("Page 91", match.page)
        assertEquals("", match.sourceUrl)
        val result = Questions { _, payload ->
            assertFalse(payload.contains("Private filename"))
            assertTrue(payload.contains("reimbursements"))
            assertTrue(payload.contains("\"page\":91"))
            """{"citations":[{"articleIndex":1,"sentenceIndex":90}]}"""
        }.ask(story, "What restricts reimbursements?")
        assertEquals(90, result.evidence.single().sentenceIndex)
    }

    @Test fun importsRemainSeparateAndLoseStaleMatchesAfterAnEdit() {
        val compared = pdf.copy(matches = listOf(DocumentMatch(1, 0, Relation.QUALIFIES)))
        val old = story.copy(documents = DocumentResearch(listOf(compared), emptyList()))
        val updated = Story(article.copy(sentences = listOf("Changed text."))).reuseResearch(old)
        assertEquals(pdf, updated.documents!!.records.single())
        assertNull(Story(report).reuseResearch(old).documents)
        val web = List(8) { pdf.copy(article = report.copy(url = "https://herald.example/$it"), kind = RecordKind.STATEMENT) }
        val fresh = old.addDocuments(DocumentResearch(web, emptyList()))
        assertEquals(8, fresh.documents!!.records.size)
        assertTrue(compared in fresh.documents.records)
    }

    @Test fun suggestionsExplainOverlappingWordsAndIgnoreTheRest() {
        val other = Story(article.copy(url = "https://news.example", title = "Votação municipal"))
        val unrelated = Story(report)
        val suggestions = relatedStories(listOf(story), listOf(other, unrelated), Library())
        assertEquals(other, suggestions.single().story)
        assertTrue("municipal" in suggestions.single().terms)
    }
}
