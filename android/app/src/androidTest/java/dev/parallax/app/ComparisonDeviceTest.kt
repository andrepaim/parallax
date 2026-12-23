package dev.parallax.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ComparisonDeviceTest {
    @get:Rule val ui = createComposeRule()
    private fun text(value: String) = ui.onNodeWithText(value, substring = true)
    private fun tap(value: String) = text(value).performScrollTo().performClick()
    private fun render(connected: Boolean = true): MutableList<Action> {
        val actions = mutableListOf<Action>()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val edition = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        val story = edition.copy(seed = edition.seed.copy(url = "https://example.org/seed"),
            demo = false, sources = edition.sources.mapIndexed { i, source -> source.copy(url = "https://example.org/$i") })
        ui.setContent { Parallax(State(connected = connected, story = story)) { actions.add(it) } }
        return actions
    }

    @Test fun overviewOpensTheCorrectClaimAndOriginal() {
        val actions = render()
        text("Overview").performClick()
        tap("Officials expect")
        text("Not found in reviewed text").performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("Open source", substring = true)[2].performScrollTo().performClick()
        assertEquals(Action.Browse("https://example.org/2"), actions.single())
    }

    @Test fun manualUrlsRequireDisclosureAndCannotPersistIntoSearch() {
        val actions = render()
        tap("Add source URLs")
        ui.onNode(hasSetTextAction()).performTextInput("https://example.org/new")
        text("Continue").performClick()
        text("usage allowance").assertExists()
        assertTrue(actions.isEmpty())
        text("Not now").performClick()
        tap("Compare again")
        text("Compare sources").performClick()
        assertEquals(Action.Compare(), actions.single())
    }

    @Test fun signedOutDisclosureBeforeConnection() {
        val actions = render(false)
        tap("Connect ChatGPT")
        text("sent to OpenAI").assertExists()
        text("Close").performClick()
        assertTrue(actions.isEmpty())
    }
}
