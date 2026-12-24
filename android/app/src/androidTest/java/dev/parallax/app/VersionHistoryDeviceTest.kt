package dev.parallax.app

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class VersionHistoryDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "history-migration-test.db"
    private val url = "https://example.org/pilot"
    private val story get() = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        .let { it.copy(demo = false, seed = it.seed.copy(url = url), documents = null, profiles = null) }

    @Test fun upgradesExistingComparisonsKeepsFiveOlderVersionsAndDeletesAllCopies() {
        val original = story
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("CREATE TABLE story(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, body TEXT NOT NULL)")
                val old = JSONObject(encodeStory(original)).apply {
                    remove("followed")
                    remove("unread")
                }.toString()
                db.execSQL("INSERT INTO story(url,body) VALUES(?,?)", arrayOf(url, old))
                db.version = 1
            }
            History(context, name).use { history ->
                val legacy = history.all().single()
                assertEquals(original, legacy)
                assertNull(legacy.savedAt)
                assertTrue(history.previous(url).isEmpty())
                val tracked = legacy.copy(followed = true)
                history.save(tracked)
                history.save(tracked.copy(unread = true, savedAt = 1L), archive = true)
                assertEquals(tracked, history.previous(url).single())
                assertEquals(original.perspectives, history.previous(url).single().perspectives)
                for (i in 2L..8L) history.save(tracked.copy(savedAt = i, unread = true), archive = true)
            }
            History(context, name).use { history ->
                assertTrue(history.all().single().unread)
                assertEquals((3L..7L).toList(), history.previous(url).map { it.savedAt })
                for (i in 0..31) {
                    val recent = Story(original.seed.copy(url = "$url/$i"))
                    history.save(recent)
                    if (i == 0) history.save(recent.copy(savedAt = 123L), archive = true)
                }
                assertEquals(31, history.all().size)
                assertTrue(history.previous("$url/0").isEmpty())
                assertEquals(5, history.previous(url).size)
                assertTrue(history.all().single { it.followed }.unread)
                history.remove(url)
                assertEquals(30, history.all().size)
                assertTrue(history.previous(url).isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun homeSeparatesFollowedStoriesAndOpensUnreadChanges() {
        val tracked = story.copy(followed = true, unread = true, checkedAt = 1749744000000)
        val screen = mutableStateOf(State(history = listOf(tracked, Story(tracked.seed.copy(
            url = "$url/other", title = "Another report")))))
        val actions = mutableListOf<Action>()
        ui.setContent {
            Parallax(screen.value) { action ->
                actions.add(action)
                when (action) {
                    is Action.Open -> screen.value = screen.value.copy(story = action.story)
                    Action.MarkReviewed -> screen.value = screen.value.copy(story = tracked.copy(unread = false))
                    else -> Unit
                }
            }
        }
        ui.onNodeWithText("Following").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Checked 2025-06-12", substring = true).assertExists()
        ui.onNodeWithText("Another report").assertExists()
        ui.onNodeWithText("Unread changes").performScrollTo().performClick()
        assertEquals(Action.Open(tracked), actions.single())
        ui.onNodeWithContentDescription("Reading options").performClick()
        ui.onNodeWithText("Unfollow story").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Unread changes").performScrollTo().performClick()
        ui.waitUntil(5_000) { ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Mark as read"))
        ui.onNodeWithText("What changed").assertIsSelected()
        ui.onNodeWithText("Mark as read").performClick()
        assertEquals(Action.MarkReviewed, actions.last())
    }
}
