package dev.parallax.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.LibrarySearchPage
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SavedSearchDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun filtersSurviveRestartAndRerunAgainstNewStoriesInTheSameCollection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "saved-search-test.db"
        val article = Article("https://example.org/news", "The council vote", "Herald", "2025-02-11",
            listOf("The transit budget doubled."))
        context.deleteDatabase(name)
        try {
            val query = History(context, name).use { history ->
                history.save(Story(article))
                history.organize(LibraryEdit.Create("City"))
                val id = history.library().shelves.single().id
                val query = LibraryQuery("doubled", id, "Herald", "English", "2025-02-01", "2025-02-28")
                for (filter in EvidenceFilter.entries) {
                    history.organize(LibraryEdit.SaveSearch(filter.name, query.copy(evidence = filter, limit = 180)))
                }
                history.organize(LibraryEdit.SaveSearch("  Élections  ", LibraryQuery("vote")))
                history.organize(LibraryEdit.SaveSearch("elections", query))
                history.organize(LibraryEdit.SaveSearch(" ", query))
                history.organize(LibraryEdit.SaveSearch("Invalid date", query.copy(until = "2025-02-30")))
                history.organize(LibraryEdit.Rename(id, "Transit"))
                query
            }
            History(context, name).use { history ->
                val searches = history.library().searches
                assertEquals(EvidenceFilter.entries.size + 1, searches.size)
                for (filter in EvidenceFilter.entries) {
                    assertEquals(query.copy(evidence = filter), searches.single { it.name == filter.name }.query)
                }
                val scoped = searches.single { it.name == "ANY" }.query
                fun run() = runBlocking { history.searchLibrary(scoped, history.all(), history.library()) }.hits
                assertTrue(run().isEmpty())
                val added = article.copy(url = "https://example.org/new")
                history.save(Story(added))
                val id = requireNotNull(scoped.shelf)
                history.organize(LibraryEdit.Include(id, added.url, true))
                assertEquals(added.url, run().single().storyUrl)
                history.organize(LibraryEdit.Remove(id))
                history.organize(LibraryEdit.SaveSearch("Stale editor", scoped))
                assertTrue(run().isEmpty())
                // A hidden orphan would still reserve its name after the collection is gone.
                history.readableDatabase.rawQuery("SELECT id FROM saved_search WHERE shelf_id IS NOT NULL", null).use {
                    assertFalse(it.moveToFirst())
                }
                val remaining = history.library().searches.single()
                assertEquals("Élections", remaining.name)
                assertEquals(LibraryQuery("vote"), remaining.query)
                history.organize(LibraryEdit.RemoveSearch(remaining.id))
                assertTrue(history.library().searches.isEmpty())
                assertEquals(2, history.all().size)
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun tapRestoresEveryFilterAndRemovalRequiresConfirmation() {
        val query = LibraryQuery("votação", 5, "Jornal", "Português", "2026-01-01", "2026-03-31", EvidenceFilter.DISPUTED)
        val saved = SavedSearch(3, "Council", query)
        val state = State(library = Library(shelves = listOf(Shelf(5, "City")), searches = listOf(saved)))
        val actions = mutableListOf<Action>()
        ui.setContent {
            ParallaxTheme { LibrarySearchPage(state, null, { actions.add(it) }, {}) }
        }
        ui.onNodeWithText("Saved searches").performClick()
        ui.onNodeWithText(saved.name).performClick()
        ui.runOnIdle { assertEquals(Action.SearchLibrary(query), actions.last()) }
        ui.onNodeWithText("Saved searches").performClick()
        ui.onNodeWithContentDescription("Remove saved search Council").performClick()
        ui.runOnIdle { assertTrue(actions.none { it is Action.Organize }) }
        ui.onNodeWithText("Remove").performClick()
        ui.runOnIdle { assertEquals(Action.Organize(LibraryEdit.RemoveSearch(saved.id)), actions.last()) }
    }
}
