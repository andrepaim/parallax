package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.account.WebLink
import dev.parallax.app.companion.entityIndex
import dev.parallax.app.ui.EntitySheet
import dev.parallax.app.ui.ParallaxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EntitySheetDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val seed = Article("https://news.example/", "Gallery reopens", "News", "",
        listOf("Ada Reed reopened the gallery.", "Reed thanked the staff."))
    private val other = Article("https://ledger.example/", "Galleries", "Ledger", "",
        listOf("Ada Reed welcomed visitors."))
    private val story = Story(seed, listOf(other))
    private val entity = entityIndex(story).single { it.name == "Ada Reed" }
    private val request = Action.Lookup(entity)
    private val actions = mutableListOf<Action>()
    private val state = mutableStateOf(State(connected = true, story = story))
    private var closed = false
    private var connecting = false
    private var jumped = -1

    private fun render() = ui.setContent {
        ParallaxTheme {
            EntitySheet(state.value, entity, { actions.add(it) }, { closed = true },
                { connecting = true }, { jumped = it })
        }
    }
    private fun tap(label: String) = ui.onNodeWithText(label, substring = true).performScrollTo().performClick()

    @Test fun signedOutReaderHasBothLocalSectionsAndCanConnectWithoutSearching() {
        state.value = State(story = story)
        render()
        ui.onNodeWithText("Search the web").assertDoesNotExist()
        ui.onNodeWithText(seed.sentences.last()).performScrollTo().assertIsDisplayed()
        tap("In other reports")
        ui.onNodeWithText("welcomed visitors", substring = true).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Connect ChatGPT").performScrollTo().performClick()
        assertTrue(closed && connecting && actions.isEmpty())
    }

    @Test fun searchRequiresDisclosureAndCanBeRetriedOrCancelled() {
        render()
        ui.onNodeWithText("320 characters from sentence 1", substring = true).assertExists()
        assertTrue(actions.isEmpty())
        tap("Search the web")
        assertEquals(request, actions.single())
        ui.runOnIdle { state.value = state.value.copy(lookup = request, error = "Check your connection.") }
        ui.onNodeWithText("No verified background available").assertExists()
        ui.onNodeWithText("Check your connection.").assertExists()
        ui.onNodeWithText(seed.sentences.first()).assertHasClickAction()
        tap("Retry web search")
        ui.runOnIdle { state.value = state.value.copy(progress = "Looking up background…", error = "") }
        tap("Cancel search")
        assertEquals(listOf(request, request, Action.Cancel), actions)
        assertFalse(closed)
    }

    @Test fun jumpingClosesTheSheetAndCancelsOnlyThisSearch() {
        state.value = state.value.copy(lookup = request, progress = "Looking up background…")
        render()
        val mention = ui.onNodeWithText(seed.sentences.last()).performScrollTo()
        assertEquals("Go to sentence 2", mention.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
        mention.performClick()
        assertTrue(closed)
        assertEquals(1, jumped)
        assertEquals(Action.Cancel, actions.single())
    }

    @Test fun closingDoesNotCancelOtherWorkOrShowAnotherSubjectsAnswer() {
        val unrelated = entity.copy(name = "Someone else")
        val source = WebLink(5, "https://example.org/")
        state.value = state.value.copy(progress = "Preparing comparison…",
            background = Background(unrelated, WebAnswer("Came ${source.label}", listOf(source))))
        render()
        ui.onNodeWithText("Came", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Cancel search").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close").performClick()
        assertTrue(closed && actions.isEmpty())
    }

    @Test fun demoHasNoWebSearchOrInventedCitations() {
        state.value = state.value.copy(story = story.copy(demo = true))
        render()
        ui.onNodeWithText("Example background · Offline").assertExists()
        ui.onNodeWithText("Web sources").assertDoesNotExist()
        ui.onNodeWithText("Search the web").assertDoesNotExist()
        tap(seed.sentences.first())
        assertEquals(0, jumped)
        assertTrue(actions.isEmpty())
    }

    @Test fun inlineCitationsAndSourceRowsOpenTheirActualDestinationsAndStaySeparateFromReporting() {
        val prefix = "Reed directs a museum 🏛. "
        val first = WebLink(prefix.length, "https://museum.example/team")
        val beforeSecond = prefix + first.label + " The match is uncertain. "
        val second = WebLink(beforeSecond.length, "https://museum.example/archive?year=2025")
        val beforeThird = beforeSecond + second.label + " "
        val repeat = WebLink(beforeThird.length, first.url)
        val answer = WebAnswer(beforeThird + repeat.label + " Check the dates.", listOf(first, second, repeat))
        state.value = state.value.copy(background = Background(entity, answer))
        render()
        ui.onNodeWithText("Search the web").assertDoesNotExist()
        ui.onNodeWithText("Web sources").assertExists()
        ui.onAllNodesWithText("museum.example").assertCountEquals(2)
        val expected = prefix + "[1] The match is uncertain. [2] [1] Check the dates."
        val paragraph = ui.onNodeWithText(expected).performScrollTo()
        val layout = mutableListOf<TextLayoutResult>()
        paragraph.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        for (offset in listOf(expected.indexOf("[1]"), expected.indexOf("[2]"), expected.lastIndexOf("[1]"))) {
            val center = layout.first().getBoundingBox(offset + 1).center
            paragraph.performTouchInput { click(center) }
        }
        tap("/team")
        tap("/archive")
        tap("In other reports")
        tap("welcomed visitors")
        assertEquals(listOf(first.url, second.url, first.url, first.url, second.url, other.url)
            .map { Action.Browse(it) }, actions)
    }
}
