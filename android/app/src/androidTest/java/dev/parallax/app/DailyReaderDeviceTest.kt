package dev.parallax.app

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DailyReaderDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "reader-v3-upgrade.db"
    private val first = Article("https://post.test/1", "River bridge", "Post", "", listOf("A new bridge opened."))
    private val second = first.copy(url = "https://post.test/2", title = "Tram extension")

    @Test fun upgradeKeepsOrganizedCopiesAndReadingOrderSurvivesRotation() {
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("CREATE TABLE story(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, body TEXT NOT NULL, followed INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("CREATE TABLE snapshot(id INTEGER PRIMARY KEY, url TEXT NOT NULL, body TEXT NOT NULL)")
                db.createLibrary()
                for (article in listOf(first, second)) {
                    db.execSQL("INSERT INTO story(url,body) VALUES(?,?)", arrayOf(article.url, encodeStory(Story(article))))
                }
                db.editLibrary(LibraryEdit.Progress(first.url, 57))
                db.editLibrary(LibraryEdit.Create("Local", second.url))
                db.version = 3
            }
            History(context, name).use { h ->
                val lib = h.library()
                assertEquals(listOf(Story(second)), lib.stories(lib.shelves.single().id, h.all()))
                assertEquals(57, lib[first.url].percent)
                for (url in listOf(first.url, second.url, first.url, "missing")) h.organize(LibraryEdit.Queue(url, true))
                assertEquals(listOf(first.url, second.url), h.library().queue)
                h.organize(LibraryEdit.ReadNext(second.url))
                repeat(36) { h.save(Story(first.copy(url = "https://post.test/recent$it"))) }
            }
            History(context, name).use { h ->
                assertEquals(listOf(second.url, first.url), h.library().queue)
                assertEquals(32, h.all().size)
                h.organize(LibraryEdit.Queue(first.url, false))
                assertTrue(Story(first) in h.all())
                h.remove(second.url)
                assertTrue(h.library().queue.isEmpty())
                h.save(Story(second))
                assertFalse(Story(first) in h.all())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun tap(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()

    @Test fun queueOpensNextStoryAndRemovesWithoutDeletion() {
        val actions = mutableListOf<Action>()
        val queued = State(history = listOf(Story(first), Story(second)), library = Library(queue = listOf(first.url, second.url)))
        ui.setContent { Parallax(queued) { actions.add(it) } }
        ui.onNodeWithText("Library").performClick()
        ui.onNodeWithText("2 queued").assertExists()
        tap("Reading queue")
        tap("Read next")
        tap(first.title)
        ui.onAllNodesWithText("Remove from queue")[0].performScrollTo().performClick()
        assertEquals(listOf(Action.Organize(LibraryEdit.ReadNext(second.url)), Action.Open(Story(first)),
            Action.Organize(LibraryEdit.Queue(first.url, false))), actions)
    }

    @Test fun checkingOriginalsRequiresSelectionAndCanBeCancelled() {
        val actions = mutableListOf<Action>()
        val screen = mutableStateOf(State(history = listOf(Story(first, followed = true),
            Story(second.copy(pasted = true), followed = true))))
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        tap("Check followed stories")
        ui.onNodeWithText("Skipped · Pasted copy").assertExists()
        tap("Clear selection")
        ui.onNodeWithText("Check selected (0)").assertIsNotEnabled()
        tap(first.title)
        assertTrue(actions.isEmpty())
        tap("Check selected (1)")
        ui.runOnIdle { screen.value = screen.value.copy(progress = "Checking original 1 of 1…") }
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(Action.CheckFollowing(listOf(first.url)), Action.Cancel), actions)
    }
}
