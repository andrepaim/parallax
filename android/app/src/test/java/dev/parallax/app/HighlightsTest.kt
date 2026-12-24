package dev.parallax.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HighlightsTest {
    private val quote = "A ponte  reabriu às 9h."
    private val article = Article("https://city.example/bridge", "Trânsito", "Diário", "",
        listOf("São Paulo.", quote, quote))
    private val mark = Highlight(article.url, 1, quote, "Conferir orçamento")

    @Test fun onlyTheExactSavedSentenceAtItsOriginalPositionIsCurrent() {
        assertTrue(mark.matches(article))
        assertFalse(mark.matches(article.copy(url = "https://other.example")))
        assertFalse(mark.matches(article.copy(restricted = true)))
        assertFalse(mark.copy(index = -1).matches(article))
        assertFalse(mark.copy(index = 3).matches(article))
        for (changed in listOf(quote.folded(), quote.replace("  ", " "), quote.dropLast(1))) {
            assertFalse(mark.matches(article.copy(sentences = listOf("São Paulo.", changed, quote))))
        }
    }

    @Test fun searchIncludesOlderQuotesAndPersonalNotesButNeverUnmarkedText() {
        val newer = mark.copy(quote = "O tráfego mudou.", note = "")
        val story = Story(article.copy(sentences = listOf("São Paulo.", newer.quote)))
        val library = Library(highlights = listOf(mark, newer, mark.copy(url = "missing")))
        val entries = library.notebook(listOf(story))
        assertEquals(listOf(false, true), entries.map { it.current })
        assertEquals(mark, entries.single { it.containsAll(listOf("diario", "transito", "orcamento", "9h")) }.highlight)
        assertEquals(newer, entries.single { it.containsAll(listOf("trafego")) }.highlight)
        assertFalse(entries.any { it.containsAll(listOf("paulo")) })
    }

    @Test fun openingAnOlderQuoteCannotAddPrivateMaterialToRequestsOrBriefs() = runBlocking {
        val story = Story(article.copy(sentences = listOf("The bridge reopened.")))
        val entry = Library(highlights = listOf(mark)).notebook(listOf(story)).single()
        val selected = listOf(entry.story)
        val request = reviewCollection(selected, "What reopened?").input
        val brief = researchBrief("Transit", selected, false).markdown()
        for (text in listOf(request, brief, encodeStory(entry.story))) {
            assertTrue(text.contains("The bridge reopened."))
            assertFalse(text.contains(mark.note))
            assertFalse(text.contains(mark.quote))
        }
    }
}
