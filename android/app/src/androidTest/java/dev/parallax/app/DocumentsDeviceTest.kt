package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DocumentsDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val actions = mutableListOf<Action>()
    private val original = Article("https://press.example/budget", "Budget", "press.example", "2025-06-12",
        listOf("The city will spend two million."))
    private val record = Article("https://city.example/vote", "Vote on public transport", "city.example", "2025-06-11",
        listOf("The city council adopts the budget.", "Transit spending may reach two million."))
    private val story = Story(original)
    private val saved = story.addDocuments(DocumentResearch(listOf(PrimaryRecord(record, RecordKind.GOVERNMENT,
        listOf(DocumentMatch(0, 1, Relation.QUALIFIES)), 0)), listOf(SourceLead("https://city.example/a.pdf", "PDF"))))
    private val screen = mutableStateOf(State(story = story, connected = true,
        catalog = ModelCatalog(listOf("default", "selected-model")),
        settings = ReaderSettings(preferredModel = "selected-model")))

    private fun tap(value: String) = ui.onNodeWithText(value).performScrollTo().performClick()

    @Test fun researchRequiresConsentAndSavedPassagesRemainAvailableOffline() {
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Compare").performClick()
        tap("Sources")
        tap("Primary sources")
        tap("Find primary sources")
        ui.onNodeWithText("selected-model", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertTrue(actions.isEmpty())
        tap("Find primary sources")
        ui.onNodeWithText("Search and compare").performClick()
        assertEquals(Action.FindDocuments(), actions.single())
        ui.runOnIdle { screen.value = screen.value.copy(progress = "Looking for primary sources…") }
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.Cancel, actions.last())
        ui.runOnIdle { screen.value = screen.value.copy(progress = "", error = "Connection lost.") }
        ui.onNodeWithText("Connection lost.").assertExists()
        tap("Find primary sources")
        ui.onNodeWithText("Search and compare").performClick()
        assertEquals(2, actions.count { it == Action.FindDocuments() })
        ui.runOnIdle {
            screen.value = screen.value.copy(story = decodeStory(encodeStory(saved)), connected = false, error = "")
        }
        ui.onNodeWithText("Find primary sources").assertDoesNotExist()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Adds context"))
        tap("Adds context")
        ui.onNodeWithText(original.sentences.single()).assertExists()
        ui.onNodeWithText("Evidence of origin").performScrollTo().assertIsDisplayed()
        tap("Open original document")
        assertEquals(Action.Browse(record.url), actions.last())
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Unverified links"))
        ui.onNodeWithText("Unverified links").assertIsDisplayed()
        ui.onNodeWithContentDescription("Back from primary sources").performClick()
        ui.onNodeWithText("1 saved record").assertExists()
        ui.onNodeWithContentDescription("Back to Compare").performClick()
        ui.onNodeWithText("Compare").assertIsSelected()
    }

    @Test fun currentStoryQuestionDisclosesRecordsAndOpensTheCorrectSource() {
        screen.value = screen.value.copy(story = saved)
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Ask").performClick()
        ui.onNodeWithText("Includes saved primary sources").assertExists()
        val question = "What is the spending cap?"
        ui.onNode(hasSetTextAction()).performTextInput(question)
        tap("Ask Parallax")
        ui.onNodeWithText("primary source excerpts", substring = true).assertExists()
        ui.onNodeWithText("Send question").performClick()
        assertEquals(Action.Ask(question), actions.single())
        val answer = runBlocking {
            Questions { _, _ -> """{"citations":[{"articleIndex":0,"sentenceIndex":1}]}""" }.ask(saved, question)
        }
        ui.runOnIdle { screen.value = screen.value.copy(answer = answer) }
        ui.onNodeWithText("Primary source").assertExists()
        ui.onNodeWithText(record.sentences.last(), substring = true).performScrollTo().performClick()
        assertEquals(Action.Browse(record.url), actions.last())
    }
}
