package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.parallax.app.ui.Parallax
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val screen = mutableStateOf(State())
    private val actions = mutableListOf<Action>()
    private val url = "https://example.org/story"

    private fun start() {
        ui.setContent {
            Parallax(screen.value) { action ->
                if (action is Action.Url) screen.value = screen.value.copy(url = action.value)
                else actions.add(action)
            }
        }
    }

    @Test fun openingNeedsAnExplicitRequestAndSupportsCancellation() {
        start()
        val open = ui.onNodeWithContentDescription("Open link")
        open.assertIsNotEnabled()
        ui.onNodeWithContentDescription("Article link").performTextInput(url)
        assertEquals(emptyList<Action>(), actions)
        open.assertIsEnabled().performClick()
        ui.runOnIdle { screen.value = screen.value.copy(progress = "Reading article…") }
        open.assertIsNotEnabled()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals(listOf(Action.Read, Action.Cancel), actions)
    }

    @Test fun localCopyNeedsAttributionAndKeepsTextOnError() {
        start()
        ui.onNodeWithText("Paste article text").performClick()
        val read = ui.onNodeWithText("Read copy")
        read.assertIsNotEnabled()
        val body = "The latest public report describes a trial of weekend buses on every route in the city. ".repeat(3)
        ui.onNodeWithText("Headline").performScrollTo().performTextInput("Trial")
        ui.onNodeWithText("Article text").performScrollTo().performTextInput(body)
        read.assertIsNotEnabled()
        ui.onNodeWithText("Original link").performScrollTo().performTextInput(url)
        read.performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf(Action.Paste("Trial", body)), actions)
        ui.runOnIdle { screen.value = screen.value.copy(error = "Check the article link.") }
        ui.onNodeWithText("Check the article link.").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(body).assertExists()
    }

    @Test fun savedArticlesReopenLocallyAndRemovalRequiresConfirmation() {
        val story = Story(Article(url, "Bus fares", "Post", "", emptyList(), restricted = true))
        screen.value = State(history = listOf(story))
        start()
        ui.onNodeWithText("Post · Restricted").performScrollTo().performClick()
        assertEquals(listOf(Action.Open(story)), actions)
        val options = ui.onNodeWithContentDescription("Article options for Bus fares")
        ui.onNodeWithText("Remove").assertDoesNotExist()
        options.performScrollTo().performClick()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals(listOf(Action.Open(story)), actions)
        options.performScrollTo().performClick()
        ui.onNodeWithText("Remove").performScrollTo().performClick()
        assertEquals(listOf(Action.Open(story), Action.Delete(story)), actions)
    }
}
