package dev.parallax.app

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LibraryDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "library-device-test.db"
    private val url = "https://example.org/report"
    private val report = Article(url, "Harbour budget", "Herald", "2025-02-11", listOf("The budget doubled."))

    @Test fun oldLibrarySurvivesUpgradeRotationReopeningAndSearch() {
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("CREATE TABLE story(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, body TEXT NOT NULL, followed INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE TABLE snapshot(id INTEGER PRIMARY KEY, url TEXT NOT NULL, body TEXT NOT NULL)")
                db.execSQL("INSERT INTO story(url,body) VALUES(?,?)", arrayOf(url, encodeStory(Story(report))))
                db.version = 2
            }
            History(context, name).use { h ->
                h.organize(LibraryEdit.Create("São Paulo", url))
                h.organize(LibraryEdit.Create("sao paulo"))
                val shelf = h.library().shelves.single()
                h.organize(LibraryEdit.Rename(shelf.id, "Port"))
                h.save(Story(report.copy(sentences = listOf("The budget tripled."))), archive = true)
                h.organize(LibraryEdit.Progress(url, 42))
                h.save(Story(report.copy(url = "$url/1")))
                h.organize(LibraryEdit.Bookmark("$url/1", true))
                h.save(Story(report.copy(url = "$url/2")))
                h.organize(LibraryEdit.Tags("$url/2", listOf("Finance", "finance")))
                for (i in 3..37) h.save(Story(report.copy(url = "$url/$i")))
            }
            History(context, name).use { h ->
                val lib = h.library()
                assertEquals(33, h.all().size)
                val shelf = lib.shelves.single()
                assertEquals("Port", shelf.name)
                assertEquals(42, lib[url].percent)
                assertTrue(lib["$url/1"].bookmarked)
                assertEquals(listOf("Finance"), lib["$url/2"].tags)
                val query = LibraryQuery("doubled", shelf.id)
                val hit = runBlocking { h.searchLibrary(query, h.all(), lib) }.hits.single()
                assertTrue(hit.older)
                assertEquals(url, hit.storyUrl)
                h.organize(LibraryEdit.Remove(shelf.id))
                assertTrue(h.library()[url].shelves.isEmpty())
                assertTrue(h.all().any { it.seed.url == url })
                h.remove(url)
                assertFalse(url in h.library().marks)
                assertTrue(h.previous(url).isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun createCollectionAddStoryAndOpenBothResearchTools() {
        context.deleteDatabase(name)
        try {
            History(context, name).use { h ->
                h.save(Story(report))
                val screen = mutableStateOf(State(history = h.all()))
                ui.setContent {
                    Parallax(screen.value) { action ->
                        if (action is Action.Organize) {
                            h.organize(action.edit)
                            screen.value = screen.value.copy(library = h.library())
                        }
                    }
                }
                ui.onNodeWithText("Library").performClick()
                tap("New collection")
                ui.onNode(hasSetTextAction()).performTextInput("City projects")
                tap("Create collection")
                ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("City projects"))
                tap("City projects")
                tap("Manage articles")
                tap("Add to collection")
                tap("Done")
                tap("Ask across stories")
                ui.onNodeWithContentDescription("Back to collection").performClick()
                tap("Research brief")
                ui.onNodeWithContentDescription("Back from research brief").performClick()
                ui.onNodeWithText("1 saved story").assertExists()
                assertEquals(listOf(Story(report)), h.library().stories(h.library().shelves.single().id, h.all()))
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun pasteXLinkFirstAndOfferPostTextWhenEmbeddingIsUnavailable() {
        val link = "https://x.com/Reporter/status/123?s=20"
        val screen = mutableStateOf(State())
        val actions = mutableListOf<Action>()
        ui.setContent {
            Parallax(screen.value) { action ->
                when (action) {
                    is Action.Url -> screen.value = screen.value.copy(url = action.value)
                    Action.Read -> {
                        actions.add(action)
                        screen.value = screen.value.copy(story = Story(Article(link, "", "x.com", "",
                            emptyList(), restricted = true, postAuthor = "@Reporter")))
                    }
                    else -> actions.add(action)
                }
            }
        }
        ui.onNodeWithContentDescription("Article link").performTextInput(link)
        ui.onNodeWithContentDescription("Open link").performClick()
        ui.onNodeWithText("X post unavailable").assertExists()
        assertEquals(link, screen.value.url)
        tap("Paste post text")
        ui.onNode(hasSetTextAction()).performTextInput("The bridge reopened.")
        // Let the keyboard settle, then invoke the enabled action independent of IME animation.
        ui.onNodeWithText("Read post").assertIsEnabled().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        ui.waitForIdle()
        assertEquals(listOf(Action.Read, Action.PastePost("The bridge reopened.")), actions)
    }
}
