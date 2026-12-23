package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TimeQuestionsDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val screen = mutableStateOf(State())
    private val actions = mutableListOf<Action>()

    private fun tap(value: String) = ui.onNodeWithText(value).performScrollTo().performClick()

    @Test fun sendsOnlyAfterConsentAndOpensTheCitedVersionOfEachSource() {
        val old = Article("https://old.test/city", "A cidade", "Diário", "2025-01-01",
            listOf("O limite foi de dois milhões."))
        val latest = Article("https://new.test/city", "City", "Herald", "2025-01-06",
            listOf("The limit is now three million."))
        val versions = listOf(Story(old), Story(latest))
        screen.value = State(story = versions.last(), previousVersions = versions.dropLast(1),
            connected = true, catalog = ModelCatalog(listOf("default", "chosen-model")),
            settings = ReaderSettings(preferredModel = "chosen-model"))
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Ask").performClick()
        tap("Saved versions")
        tap("What changed?")
        ui.onNodeWithText("chosen-model", substring = true).assertExists()
        ui.onNodeWithText("dates from 2 saved versions", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertTrue(actions.isEmpty())
        tap("What changed?")
        ui.onNodeWithText("Send question").performClick()
        assertEquals(Action.Ask("What changed?", acrossTime = true), actions.single())
        val request = actions.single() as Action.Ask
        val answer = runBlocking {
            askAcrossTime(versions, request.question) { _, _ -> """{"citations":[0,1]}""" }
        }
        ui.runOnIdle { screen.value = screen.value.copy(answer = answer) }
        ui.onNodeWithText("Published 2025-01-01 · Version 1 · Save date unknown").assertExists()
        ui.onNodeWithText("dois milhões", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Saved report").assertExists()
        tap("Open publisher page")
        assertEquals(Action.Browse(old.url), actions.last())
        ui.onNodeWithContentDescription("Close").performClick()
        ui.runOnIdle { screen.value = screen.value.copy(story = versions.last().copy(followed = true)) }
        ui.onNodeWithText("three million", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Version 2 · Save date unknown").assertExists()
        tap("Open publisher page")
        assertEquals(Action.Browse(latest.url), actions.last())
        ui.onNodeWithContentDescription("Close").performClick()
        tap("Current story")
        ui.onNodeWithText("dois milhões", substring = true).assertDoesNotExist()
    }
}

class TimeQuestionsSampleDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun tap(value: String) = ui.onNodeWithText(value).performScrollTo().performClick()
    private fun awaitAnswer(value: String) {
        ui.waitUntil(5000) {
            ui.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun offlineExampleAnswersAllFourQuestionsAndOpensTheOldCopy() {
        ui.onNodeWithText("Explore a sample story", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Ask").performClick()
        tap("Saved versions")
        tap("What changed?")
        awaitAnswer("$1 million")
        ui.onNodeWithText("$1 million", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Saved report").assertExists()
        ui.onNodeWithText("Open publisher page").assertDoesNotExist()
        ui.onNodeWithText("10%", substring = true).assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        tap("Who reported the spending limit first?")
        awaitAnswer("Council resolution has the earliest")
        ui.onNodeWithText("may spend up to", substring = true).performScrollTo().assertIsDisplayed()
        tap("How did the ridership claim evolve?")
        awaitAnswer("Correction")
        tap("What remains open?")
        awaitAnswer("final cost depends")
        ui.onNodeWithText("Connect ChatGPT").assertDoesNotExist()
    }
}
