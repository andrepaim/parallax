package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AutomaticLinkDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val url = "https://x.com/Reporter/status/123"
    private val story = Story(Article(url, "Reporter update", "x.com", "", listOf("Bridge open."), postAuthor = "@Reporter"))
    private val other = Story(story.seed.copy(url = "https://post.org/2", title = "Local elections"))
    private val settings = ReaderSettings(automatic = AutoAnalysis(enabled = true))
    private val screen = mutableStateOf(State(connected = true, settings = settings, url = url))
    private val actions = mutableListOf<Action>()
    private fun show() {
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
    }

    @Test fun homeCanBypassProcessingForOnePublicLink() {
        show()
        val option = ui.onNodeWithText("Analyze this link if new")
        option.assertIsOn().performClick()
        option.assertIsOff()
        assertTrue(actions.isEmpty())
        ui.onNodeWithContentDescription("Open link").performClick()
        assertEquals(listOf(Action.ReadWithoutAnalysis), actions)
        ui.runOnIdle { screen.value = screen.value.copy(url = "", story = story) }
        ui.onNodeWithText("Bridge open.").assertExists()
        ui.runOnIdle { screen.value = screen.value.copy(url = other.seed.url, story = null) }
        option.assertIsOn()
        ui.onNodeWithContentDescription("Open link").performClick()
        assertEquals(Action.Read, actions.last())
    }

    @Test fun cancellingWhileReadingTargetsOnlyThatLinkAndKeepsTheTab() {
        val running = AnalysisStatus("Checking sources…", true)
        screen.value = screen.value.copy(story = story, url = "", analysis = mapOf(url to running))
        show()
        ui.onNodeWithText("Ask").performClick()
        ui.onNodeWithText("Checking sources…").assertIsDisplayed()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.CancelAnalysis(url), actions.last())
        ui.runOnIdle { screen.value = screen.value.copy(analysis = mapOf(url to AnalysisStatus("Analysis stopped."))) }
        ui.onNodeWithText("Ask").assertIsSelected()
        ui.onNodeWithText("Article").performClick()
        ui.onNodeWithText("Analysis stopped.").assertExists()
    }

    @Test fun savingAStageKeepsHistoryOrderDoesNotArchiveAndCannotRestoreADeletedStory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "automatic-link-test.db"
        context.deleteDatabase(name)
        try {
            History(context, name).use { history ->
                history.save(story)
                history.save(other)
                val result = story.copy(summary = "A summary", sources = listOf(other.seed))
                assertTrue(history.enrich(result))
                assertEquals(listOf(other, result), history.all())
                assertTrue(history.previous(url).isEmpty())
                history.remove(url)
                assertFalse(history.enrich(result))
                assertEquals(listOf(other), history.all())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
