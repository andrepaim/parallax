package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.CollectionAskPage
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CollectionAskDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val article = Article("https://herald.test/bus", "Bus trial", "Herald", "2025-02-01",
        listOf("The forecast uses ticket sales."))
    private val pdf = Article("", "Transit study", "", "", listOf("The survey counted 200 riders."), pageNumbers = listOf(4))
    private val study = PrimaryRecord(pdf, RecordKind.IMPORTED_PDF, emptyList())
    private val second = Story(article.copy(title = "County forecast", url = "https://post.test/bus", restricted = true),
        documents = DocumentResearch(listOf(study), emptyList()))
    private val scope = mutableStateOf(listOf(Story(article), second))
    private val state = mutableStateOf(State(connected = true, catalog = ModelCatalog(listOf("first", "chosen-model")),
        settings = ReaderSettings(preferredModel = "chosen-model")))
    private val actions = mutableListOf<Action>()
    private var accountOpened = false

    private fun show() = ui.setContent {
        ParallaxTheme {
            CollectionAskPage("Transit", scope.value, state.value, { actions.add(it) }, { accountOpened = true }, {})
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()
    private fun await(text: String) {
        ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun previewsBeforeSendingAndInspectsTheExactSavedReportAndPage() {
        show()
        val prompt = "What evidence supports the forecasts?"
        tap(prompt)
        tap("Review passages")
        await("Send question")
        ui.onNodeWithText("chosen-model", substring = true).assertExists()
        ui.onNodeWithText("2 of 2 stories", substring = true).assertExists()
        ui.onNodeWithText("usage allowance", substring = true).assertExists()
        ui.onNodeWithText("private details", substring = true).assertExists()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(pdf.sentences.first()))
        ui.onNodeWithText(pdf.sentences.first()).performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Back to question").performClick()
        assertTrue(actions.isEmpty())
        tap("Review passages")
        await("Send question")
        tap("Send question")
        assertEquals(Action.AskCollection(scope.value, prompt), actions.single())
        val answer = runBlocking { askCollection(scope.value, prompt) { _, _ -> """{"citations":[0,1]}""" } }
        ui.runOnIdle { state.value = state.value.copy(collectionAnswer = answer) }
        tap(article.sentences.first())
        ui.onNodeWithText("Saved passage").assertExists()
        tap("Open publisher page")
        assertEquals(Action.Browse(article.url), actions.last())
        ui.onNodeWithContentDescription("Close").performClick()
        tap(pdf.sentences.first())
        ui.onNodeWithText("Page 4").assertExists()
        ui.onNodeWithText("Open publisher page").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.runOnIdle { scope.value = listOf(Story(article)) }
        ui.onNodeWithText(pdf.sentences.first()).assertDoesNotExist()
        ui.onNodeWithText(article.sentences.first()).assertDoesNotExist()
    }

    @Test fun connectionAndCancellationNeverSubmitTheQuestion() {
        state.value = State()
        show()
        tap("Where do publishers disagree?")
        tap("Review passages")
        await("Connect ChatGPT")
        ui.onNodeWithText("Send question").assertDoesNotExist()
        tap("Connect ChatGPT")
        assertTrue(accountOpened)
        assertTrue(actions.isEmpty())
        tap("Edit question")
        ui.runOnIdle { state.value = state.value.copy(progress = "Checking the collection…") }
        ui.onNodeWithText("Review passages").assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.Cancel, actions.single())
        ui.runOnIdle { state.value = state.value.copy(progress = "", error = "Check your connection and retry.") }
        ui.onNodeWithText("Check your connection and retry.").assertExists()
        ui.onNodeWithText("Review passages").assertIsEnabled()
    }
}
