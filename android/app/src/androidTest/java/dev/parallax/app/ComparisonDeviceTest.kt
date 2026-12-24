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

    @Test fun summaryAndClaimListOpenTheCorrectClaimAndOriginal() {
        val actions = render()
        text("The council authorized").assertDoesNotExist()
        text("Express buses are excluded").assertDoesNotExist()
        text("Council resolution").assertDoesNotExist()
        ui.onNodeWithText("Compare").performClick()
        text("The council authorized").assertIsDisplayed()
        text("1 agrees · 2 differ").assertIsDisplayed()
        text("Express buses are excluded").assertExists()
        tap("Officials expect")
        text("Express buses are excluded").assertDoesNotExist()
        text("Not found").performScrollTo().assertIsDisplayed()
        text("Council resolution").performScrollTo().performClick()
        assertEquals(Action.Browse("https://example.org/2"), actions.single())
    }

    @Test fun claimListAndSampleSourceKeepSelectedClaim() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val story = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        ui.setContent { Parallax(State(story = story)) { error("The sample should stay offline") } }
        ui.onNodeWithText("Compare").performClick()
        ui.onNodeWithText("Which buses are free?").assert(hasStateDescription("Expanded"))
        tap("What will it cost?")
        ui.onNodeWithText("Which buses are free?").assert(hasStateDescription("Collapsed"))
        ui.onNodeWithText("What will it cost?").assert(hasStateDescription("Expanded")).assertIsDisplayed()
        text("spending ceiling").assertExists()
        text("The council capped spending").performScrollTo().performClick()
        text("Fictional source").assertExists()
        ui.onAllNodesWithText("monthly passenger counts", substring = true).onLast().performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Close").performClick()
        text("spending ceiling").assertExists()
        tap("Show in article")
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
        ui.onNodeWithText("Table").assertDoesNotExist()
        val next = source.copy(publisher = "Second Post", url = "https://second.example/c")
        ui.runOnIdle { story.value = story.value.copy(sources = listOf(source, next),
            overviewEvidence = listOf(Detail(0, 0), Detail(1, 0))) }
        ui.onNodeWithText("Table").assertDoesNotExist()
        tap("Publishers, connections")
        ui.onNodeWithText("2. Bay Daily").assertExists()
        ui.onNodeWithText("3. Second Post").assertExists()
        ui.onNodeWithText("Primary sources").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back to Compare").performClick()
        ui.runOnIdle { story.value = story.value.copy(sources = listOf(source),
            overviewEvidence = listOf(Detail(0, 0))) }
        text("Compare sources").assertDoesNotExist()
        text("Evidence and gaps").assertDoesNotExist()
        ui.onNodeWithText("Article").performClick()
        text("Fares are waived").assertDoesNotExist()
        tap("View accessible coverage")
        text("What else was reported?").assertDoesNotExist()
        text("Fares are waived").assertExists()
        ui.runOnIdle { story.value = Story(seed, notes = listOf("No matching reports."), overviewEvidence = emptyList()) }
        text("No matching reports.").assertExists()
        text("Find accessible coverage").assertIsEnabled()
        text("Fares are waived").assertDoesNotExist()
    }

    @Test fun savedDetailsWithoutClaimsStillOpenInTheTable() {
        val seed = Article("https://example.org", "Trial", "Post", "", listOf("Fares are waived."))
        val source = seed.copy(publisher = "Ledger", sentences = listOf("The trial runs for a month."))
        val saved = Story(seed, sources = listOf(source), additions = listOf(Detail(0, 0)))
        ui.setContent { Parallax(State(story = saved)) { error("No request expected") } }
        ui.onNodeWithText("Compare").performClick()
        text("The trial runs for a month.").assertExists()
        ui.onNodeWithText("Table").performClick()
        ui.onNodeWithText("Extra details").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("List").performScrollTo().performClick()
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
        ui.onNodeWithText("Compare again").assertIsEnabled()
    }

    @Test fun permissionIsAskedOnceAndCanBeWithdrawnInSettings() {
        val seed = Article("https://example.org/news", "Bus fares", "Post", "", listOf("The trial starts on Friday."))
        val report = seed.copy(url = "https://example.net/b", publisher = "Daily")
        val compared = Story(seed, listOf(report), listOf(Claim(0, listOf(Evidence(0, 0, Relation.AGREES)))))
        val screen = mutableStateOf(State(connected = true, story = compared))
        val requests = mutableListOf<Action>()
        ui.setContent {
            Parallax(screen.value) { action ->
                if (action is Action.UpdateSettings) screen.value = screen.value.copy(settings = action.settings)
                else if (action != Action.RefreshModels) requests.add(action)
            }
        }
        fun confirm(label: String) = ui.onNode(hasText(label) and hasAnyAncestor(isDialog())).performClick()
        ui.onNodeWithText("Compare").performClick()
        // Backing out never records permission, even with the box ticked.
        ui.onNodeWithText("Compare again").performScrollTo().performClick()
        confirm("Don’t ask again")
        confirm("Not now")
        assertEquals(RequestConsent.UNDECIDED, screen.value.settings.requests)
        assertTrue(requests.isEmpty())
        // One confirmation without the box covers one request only.
        ui.onNodeWithText("Compare again").performScrollTo().performClick()
        confirm("Compare sources")
        assertEquals(RequestConsent.UNDECIDED, screen.value.settings.requests)
        ui.onNodeWithText("Compare again").performScrollTo().performClick()
        confirm("Don’t ask again")
        confirm("Compare sources")
        assertEquals(RequestConsent.ALLOWED, screen.value.settings.requests)
        ui.onNodeWithText("Compare again").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNode(isDialog()).assertDoesNotExist()
        assertEquals(List(3) { Action.Compare() }, requests)
        ui.onNodeWithContentDescription("Reading options").performClick()
        tap("Settings")
        ui.onNodeWithText("Ask before each request").performScrollTo().assertIsOff().performClick().assertIsOn()
        assertEquals(RequestConsent.EACH_TIME, screen.value.settings.requests)
        ui.onNodeWithContentDescription("Back from settings").performClick()
        ui.onNodeWithText("Compare again").performScrollTo().performClick()
        ui.onNodeWithText("Don’t ask again").assertDoesNotExist()
        confirm("Compare sources")
        assertEquals(4, requests.size)
    }

    @Test fun importedPdfQuestionsAlwaysAsk() {
        val seed = Article("https://example.org/news", "Bus fares", "Post", "", listOf("The trial starts on Friday."))
        val pdf = PrimaryRecord(Article("", "Minutes.pdf", "", "", listOf("The trial was approved."), pageNumbers = listOf(1)),
            RecordKind.IMPORTED_PDF, emptyList())
        val screen = mutableStateOf(State(connected = true, settings = ReaderSettings(requests = RequestConsent.ALLOWED),
            story = Story(seed, documents = DocumentResearch(listOf(pdf), emptyList()))))
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Ask").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("When?")
        tap("Ask Parallax")
        text("imported PDF text and page numbers").assertExists()
        assertTrue(actions.isEmpty())
        text("Send question").performClick()
        assertEquals(Action.Ask("When?"), actions.single())
        ui.runOnIdle { screen.value = screen.value.copy(story = Story(seed)) }
        ui.onNode(hasSetTextAction()).performTextInput("Where?")
        tap("Ask Parallax")
        ui.waitForIdle()
        assertEquals(Action.Ask("Where?"), actions.last())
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
