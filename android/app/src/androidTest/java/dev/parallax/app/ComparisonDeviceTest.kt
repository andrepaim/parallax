package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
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
        text("The council authorized").assertDoesNotExist()
        text("Express buses are excluded").assertDoesNotExist()
        text("Council resolution").assertDoesNotExist()
        ui.onNodeWithText("Overview").performClick()
        text("The council authorized").assertExists()
        tap("Officials expect")
        ui.onNodeWithText("Compare").assertIsSelected()
        text("Officials expect").assertExists()
        text("Not found in reviewed text").performScrollTo().assertIsDisplayed()
        text("Council resolution").performScrollTo().performClick()
        assertEquals(Action.Browse("https://example.org/2"), actions.single())
    }

    @Test fun pickerAndSampleSourceKeepSelectedClaim() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val story = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        ui.setContent { Parallax(State(story = story)) { error("The sample should stay offline") } }
        ui.onNodeWithText("Compare").performClick()
        ui.onNodeWithContentDescription("Previous claim").assertIsNotEnabled()
        tap("Claim 1 of 3")
        tap("What will it cost?")
        text("Claim 2 of 3").assertExists()
        text("spending ceiling").assertExists()
        tap("Bay Daily")
        text("Fictional source").assertExists()
        text("monthly passenger counts").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Close").performClick()
        text("Claim 2 of 3").assertExists()
        tap("Return to passage")
        ui.onNodeWithText("Article").assertIsSelected()
        text("The pilot will cost").assertIsSelected().assertIsDisplayed()
    }

    @Test fun manualUrlsRequireDisclosureAndCannotPersistIntoSearch() {
        val actions = render()
        ui.onNodeWithText("Compare").performClick()
        tap("Add sources")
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
        ui.onNodeWithText("Compare").performClick()
        ui.onNodeWithText("Connect ChatGPT").performScrollTo().performClick()
        text("sent to OpenAI").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        assertTrue(actions.isEmpty())
    }

    @Test fun restrictedSearchRequiresConsentAndNeverComparesTheUnavailableBody() {
        val actions = mutableListOf<Action>()
        val seed = Article("https://example.org/news", "", "example.org", "", emptyList(), restricted = true)
        val story = mutableStateOf(Story(seed))
        ui.setContent { Parallax(State(connected = true, story = story.value)) { actions.add(it) } }
        tap("Find accessible coverage")
        ui.onNodeWithText("Compare").assertIsSelected()
        text("Find accessible coverage").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("City votes on fares")
        ui.onNodeWithText("Article").performClick()
        ui.onNodeWithText("Compare").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("City votes on fares")
        tap("Find accessible coverage")
        text("original body is unavailable").assertExists()
        assertTrue(actions.isEmpty())
        text("Find reports").performClick()
        assertEquals(Action.Compare(headline = "City votes on fares"), actions.single())
        val source = Article("https://news.example/b", "Bus fares", "Bay Daily", "", listOf("Fares are waived."))
        ui.runOnIdle { story.value = Story(seed.copy(title = "City votes on fares"),
            listOf(source), overviewEvidence = listOf(Detail(0, 0))) }
        text("Fares are waived").performScrollTo().assertIsDisplayed()
        text("Coverage matrix").assertDoesNotExist()
        text("Source connections").assertDoesNotExist()
        val next = source.copy(publisher = "Second Post", url = "https://second.example/c")
        ui.runOnIdle { story.value = story.value.copy(sources = listOf(source, next),
            overviewEvidence = listOf(Detail(0, 0), Detail(1, 0))) }
        text("Coverage matrix").assertDoesNotExist()
        text("Source connections").assertExists()
        ui.runOnIdle { story.value = story.value.copy(sources = listOf(source),
            overviewEvidence = listOf(Detail(0, 0))) }
        text("Compare sources").assertDoesNotExist()
        text("How other sources put it").assertDoesNotExist()
        ui.onNodeWithText("Article").performClick()
        text("Fares are waived").assertDoesNotExist()
        ui.onNodeWithText("Overview").performClick()
        text("What else was reported?").assertDoesNotExist()
        tap("View accessible coverage")
        text("Fares are waived").assertExists()
        ui.runOnIdle { story.value = Story(seed, notes = listOf("No matching reports."), overviewEvidence = emptyList()) }
        text("No matching reports.").assertExists()
        text("Find accessible coverage").assertIsEnabled()
        text("Fares are waived").assertDoesNotExist()
    }

    @Test fun savedDetailsWithoutClaimsStillOpenInTheMatrix() {
        val seed = Article("https://example.org", "Trial", "Post", "", listOf("Fares are waived."))
        val source = seed.copy(publisher = "Ledger", sentences = listOf("The trial runs for a month."))
        val saved = Story(seed, sources = listOf(source), additions = listOf(Detail(0, 0)))
        ui.setContent { Parallax(State(story = saved)) { error("No request expected") } }
        ui.onNodeWithText("Compare").performClick()
        text("The trial runs for a month.").assertExists()
        tap("Coverage matrix")
        ui.onNodeWithContentDescription("Back to Compare").performClick()
        text("The trial runs for a month.").assertExists()
    }

    @Test fun articleScrollAndSelectedClaimSurviveTabChanges() {
        val lines = List(60) { "A passage in the article numbered $it." }
        val seed = Article("https://example.org/story", "Local transport", "Courier", "", lines)
        val story = Story(seed, claims = listOf(Claim(49, emptyList())))
        ui.setContent { Parallax(State(story = story)) {} }
        val passage = ui.onNodeWithText(lines[49], substring = true)
        passage.performScrollTo().assertIsDisplayed()
        val top = passage.fetchSemanticsNode().boundsInRoot.top
        passage.performClick()
        ui.onNodeWithText("Compare").assertIsSelected()
        text("No matching evidence").assertExists()
        ui.onNodeWithText("Article").performClick()
        passage.assertIsSelected().assertIsDisplayed()
        assertEquals(top, passage.fetchSemanticsNode().boundsInRoot.top, 1f)
        text("No matching evidence").assertDoesNotExist()
    }

    @Test fun comparisonCanFinishWhileReadingAndRecoverAfterRefreshFails() {
        val seed = Article("https://example.org/news", "Bus fares", "Post", "", listOf("The trial starts on Friday."))
        val screen = mutableStateOf(State(connected = true, story = Story(seed)))
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Compare").performClick()
        ui.onNode(hasText("Compare sources") and hasClickAction()).performScrollTo().performClick()
        ui.onNode(hasText("Compare sources") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(Action.Compare(), actions.single())
        ui.runOnIdle { screen.value = screen.value.copy(progress = "Preparing comparison…") }
        text("Preparing comparison").assertExists()
        text("Cancel").assertIsEnabled()
        ui.onNodeWithText("Article").performClick()
        val source = seed.copy(publisher = "Daily", sentences = listOf("The first trip runs Friday morning."))
        val compared = Story(seed, listOf(source), listOf(Claim(0, listOf(Evidence(0, 0, Relation.AGREES)))))
        ui.runOnIdle { screen.value = screen.value.copy(story = compared, progress = "") }
        ui.onNodeWithText("Article").assertIsSelected()
        text("Friday morning").assertDoesNotExist()
        tap("The trial starts")
        text("Friday morning").assertExists()
        ui.runOnIdle { screen.value = screen.value.copy(error = "Connection lost.") }
        text("Connection lost.").assertExists()
        text("Friday morning").assertExists()
        text("Compare again").assertIsEnabled()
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
