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

    @Test fun restrictedSearchRequiresConsentAndNeverComparesTheUnavailableBody() {
        val actions = mutableListOf<Action>()
        val seed = Article("https://example.org/news", "", "example.org", "", emptyList(), restricted = true)
        val story = androidx.compose.runtime.mutableStateOf(Story(seed))
        ui.setContent { Parallax(State(connected = true, story = story.value)) { actions.add(it) } }
        text("Find accessible coverage").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("City votes on fares")
        tap("Find accessible coverage")
        text("original body is unavailable").assertExists()
        assertTrue(actions.isEmpty())
        text("Find reports").performClick()
        assertEquals(Action.Compare(headline = "City votes on fares"), actions.single())
        val source = Article("https://news.example/b", "Bus fares", "Bay Daily", "", listOf("Fares are waived."))
        ui.runOnIdle { story.value = Story(seed.copy(title = "City votes on fares"),
            listOf(source), overviewEvidence = listOf(Detail(0, 0))) }
        text("Fares are waived").performScrollTo().assertIsDisplayed()
        text("Compare sources").assertDoesNotExist()
        text("Overview").performClick()
        text("What am I missing?").assertDoesNotExist()
        text("Fares are waived").assertExists()
        text("Use the Article tab").assertDoesNotExist()
        ui.runOnIdle { story.value = Story(seed, overviewEvidence = emptyList()) }
        text("Use the Article tab").assertExists()
        text("Fares are waived").assertDoesNotExist()
    }

    @Test fun explainingARealStoryRequiresExplicitConfirmation() {
        val actions = render()
        text("The pilot will cost").performScrollTo().performTouchInput { longClick() }
        text("one sentence on either side").assertExists()
        assertTrue(actions.isEmpty())
        ui.onNodeWithText("English").performClick()
        tap("Send and explain")
        assertEquals(Action.Explain(1, false, false), actions.single())
    }
}
