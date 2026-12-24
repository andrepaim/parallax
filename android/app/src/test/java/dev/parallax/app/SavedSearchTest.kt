package dev.parallax.app

import org.junit.Assert.*
import org.junit.Test

class SavedSearchTest {
    @Test fun aFilterAloneCanBeSavedButWhitespaceAndPagingAreNotCriteria() {
        val blank = LibraryQuery("  ", publisher = "\t", limit = 120)
        assertFalse(blank.hasCriteria())
        for (query in listOf(blank.copy(text = "elections"), blank.copy(publisher = "Journal"),
            blank.copy(shelf = 7), blank.copy(language = "Português"), blank.copy(from = "2026-02-01"),
            blank.copy(until = "2026-03-01"), blank.copy(evidence = EvidenceFilter.ANONYMOUS))) {
            assertTrue(query.hasCriteria())
        }
    }

    @Test fun aRenamedCollectionKeepsItsScopeAndReusingItsNameCannotRestoreIt() {
        val saved = SavedSearch(1, "Cities", LibraryQuery("rail", shelf = 7))
        val shelf = Shelf(7, "Transport")
        assertNull(saved.query.searchError(listOf(shelf.copy(name = "Transit"))))
        assertNotNull(saved.query.searchError(listOf(shelf.copy(id = 8))))
        assertNotNull(saved.query.searchError(emptyList()))
        assertNull(saved.query.copy(shelf = null).searchError(emptyList()))
        assertNotNull(saved.query.copy(from = "2026-02-29").searchError(listOf(shelf)))
    }
}
