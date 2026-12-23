package dev.parallax.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.EvolutionPage
import dev.parallax.app.ui.Parallax
import dev.parallax.app.ui.ParallaxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EvolutionDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<Action>()
    private val state = mutableStateOf(State())
    private val sample by lazy {
        sampleVersions(edition(ui.activity.assets.open("edition.json").bufferedReader().use { it.readText() }))
    }

    private fun tap(label: String) = ui.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
    private fun close() = ui.onNodeWithContentDescription("Close").performClick()
    private fun list(): SemanticsNodeInteraction {
        ui.waitUntil(5_000) { ui.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        return ui.onNode(hasScrollToIndexAction())
    }
    private fun row(text: String): SemanticsNodeInteraction {
        val match = hasText(text) and hasClickAction()
        list().performScrollToNode(match)
        return ui.onNode(match).performScrollTo().assertIsDisplayed()
    }

    private fun render(story: Story, scale: Float = 1f, account: () -> Unit = {}) {
        state.value = State(story = story, connected = true,
            catalog = ModelCatalog(listOf("default-model", "selected-model")),
            settings = ReaderSettings(preferredModel = "selected-model"))
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                ParallaxTheme {
                    Box(Modifier.width(312.dp)) {
                        EvolutionPage(state.value, { actions.add(it) }, account) {}
                    }
                }
            }
        }
        list()
    }

    @Test fun offlineJourneyOpensTheRightEvidenceAndRestoresRevisions() {
        val current = sample.last()
        val older = sample[1]
        ui.setContent {
            Parallax(State(story = current, previousVersions = sample.dropLast(1))) { error("Unexpected $it") }
        }
        ui.onNodeWithText("Compare").performClick()
        tap("Story evolution")
        list()
        ui.onNodeWithText("Check for developments").assertDoesNotExist()
        row("Published 2025-06-09").assertTextContains("First seen · 2025-06-12 16:00 UTC").performClick()
        ui.onNodeWithText(current.sources[2].sentences.first()).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Open publisher page").assertDoesNotExist()
        close()
        list().performScrollToNode(hasText("Correction notice"))
        row("What changed").performClick()
        list().performScrollToNode(hasText("Changed figure"))
        row(older.seed.sentences[1]).performClick()
        ui.onNode(hasText("Version 2 · 2025-06-11 16:00 UTC") and !hasClickAction()).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Sentence 2").performScrollTo().assertIsDisplayed()
        close()
        row("Revisions").performClick()
        row(older.sources.first().title).assertTextContains("Earlier headline · Version 2 · 2025-06-11 16:00 UTC")
        row(older.seed.sentences[1]).assertTextContains("Removed · Version 2 · 2025-06-11 16:00 UTC")
        row(current.seed.sentences[1]).assertTextContains("Added · Version 3 · 2025-06-12 16:00 UTC")
        row("Read version 2").performClick()
        ui.onNodeWithText("Saved version").assertIsDisplayed()
        ui.onNodeWithText("Saved perspectives").performScrollTo().assertIsDisplayed()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        row("Revisions").assertIsSelected()
        ui.onNodeWithContentDescription("Back to reader").performClick()
        ui.onNodeWithText("Compare").assertIsSelected()
    }

    @Test fun manualCheckDisclosesTheModelAndCanBeCancelledOrRetriedWithoutChatGPT() {
        val original = sample.last().copy(demo = false, seed = sample.last().seed.copy(url = "https://example.org"))
        render(original)
        tap("Follow")
        assertEquals(Action.ToggleFollow, actions.single())
        ui.runOnIdle { state.value = state.value.copy(story = original.copy(followed = true)) }
        list()
        ui.onNodeWithText("Unfollow").assertExists()
        tap("Check for developments")
        ui.onNodeWithText("selected-model", substring = true).assertExists()
        ui.onNodeWithText("update Perspectives", substring = true).assertExists()
        tap("Cancel")
        assertEquals(1, actions.size)
        tap("Check for developments")
        tap("Check with ChatGPT")
        assertEquals(Action.CheckDevelopments(true), actions.last())
        ui.runOnIdle { state.value = state.value.copy(progress = "Checking…") }
        ui.onNodeWithText("Check for developments").assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.Cancel, actions.last())
        ui.runOnIdle { state.value = state.value.copy(progress = "", error = "Couldn’t check coverage.") }
        ui.onNodeWithText("Couldn’t check coverage.").assertExists()
        tap("Check for developments")
        tap("Check original only")
        assertEquals(Action.CheckDevelopments(false), actions.last())
        ui.runOnIdle {
            state.value = state.value.copy(story = original.copy(unread = true, followed = true),
                previousVersions = listOf(sample[1]), error = "", checkMessage = "New reporting saved.")
        }
        list()
        ui.onNodeWithText("New reporting saved.").assertExists()
        ui.onNodeWithText("Unread changes").assertExists()
        row("Mark as read").performClick()
        assertEquals(Action.MarkReviewed, actions.last())
    }

    @Test fun narrowScreenWithLargeTextKeepsUnknownDatesAndPastedCopyControlsAccessible() {
        val seed = Article("https://example.org/story", "Transporte público", "Jornal", "2025-02-30",
            listOf("A prefeitura aprovou o projeto."), pasted = true)
        var opened = false
        render(Story(seed), scale = 2f) { opened = true }
        row("Publication date unknown").assertTextContains("First seen · Unknown").performClick()
        tap("Open publisher page")
        assertEquals(Action.Browse(seed.url), actions.single())
        close()
        list().performScrollToIndex(0)
        ui.runOnIdle { state.value = state.value.copy(connected = false) }
        tap("Check for developments")
        ui.onNodeWithText("Check original only").assertDoesNotExist()
        ui.onNodeWithText("skip the original page", substring = true).assertExists()
        tap("Connect ChatGPT")
        ui.runOnIdle { assertTrue(opened) }
        assertEquals(1, actions.size)
    }

    @Test fun readingMenuOpensLongRevisionsAndKeepsTheEarlierQuoteInContext() {
        val old = Article("https://example.org/story", "Roadworks", "News", "", List(15) { "Old passage $it." })
        val fresh = old.copy(sentences = List(15) { "New passage $it." })
        ui.setContent {
            Parallax(State(story = Story(fresh), previousVersions = listOf(Story(old)))) { error("Unexpected $it") }
        }
        ui.onNodeWithContentDescription("Reading options").performClick()
        tap("Story evolution")
        row("Revisions").performClick()
        row("Show 30 changed passages").performClick()
        row(old.sentences.last()).performClick()
        ui.onNodeWithText("Sentence 15").performScrollTo().assertIsDisplayed()
        ui.onNode(hasText(old.sentences[13]) and !hasClickAction()).assertExists()
        val first = hasText(old.sentences.first()) and !hasClickAction()
        ui.onNode(first).assertDoesNotExist()
        tap("Read full saved report")
        ui.onNode(first).performScrollTo().assertIsDisplayed()
        close()
        ui.onNodeWithContentDescription("Back to top").performClick()
        ui.onNodeWithText("Check for developments").assertIsDisplayed()
    }
}
