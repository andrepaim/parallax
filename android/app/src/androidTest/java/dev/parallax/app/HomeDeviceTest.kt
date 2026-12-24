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

    @Test fun homeAndLibraryKeepTheirPlaceAndASharedLinkReturnsHome() {
        val story = Story(Article(url, "Bus fares", "Post", "", listOf("Fares fall on Friday.")))
        screen.value = State(history = listOf(story), library = Library(queue = listOf(url)))
        start()
        ui.onNodeWithText("Home").assertIsSelected()
        ui.onNodeWithText("Search saved articles").assertDoesNotExist()
        ui.onNodeWithText("Library").performClick()
        ui.onNodeWithText("Search saved articles").assertExists()
        ui.onNodeWithText("1 queued").assertExists()
        ui.onNodeWithText("Bookmarks").performClick()
        ui.onNodeWithText("Open an article, tap Save", substring = true).assertExists()
        ui.onNodeWithText("Home").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back to library").performClick()
        // Opening and closing a story returns to the section it came from.
        ui.runOnIdle { screen.value = screen.value.copy(story = story) }
        ui.onNodeWithText("Fares fall on Friday.").assertExists()
        ui.runOnIdle { screen.value = screen.value.copy(story = null) }
        ui.onNodeWithText("1 queued").assertExists()
        ui.runOnIdle { screen.value = screen.value.copy(url = url) }
        ui.onNodeWithText("Home").assertIsSelected()
        ui.onNodeWithContentDescription("Open link").assertIsEnabled()
    }

    @Test fun oneSaveActionCoversBookmarksQueueAndCollections() {
        val story = Story(Article(url, "Bus fares", "Post", "", listOf("Fares fall on Friday.")))
        screen.value = State(story = story, history = listOf(story), library = Library(shelves = listOf(Shelf(7, "City"))))
        start()
        val save = ui.onNodeWithContentDescription("Save article")
        save.assert(hasStateDescription("Not saved")).performClick()
        for (place in listOf("Bookmarks", "Reading queue", "City")) ui.onNodeWithText(place).performScrollTo().performClick()
        assertEquals(listOf(LibraryEdit.Bookmark(url, true), LibraryEdit.Queue(url, true), LibraryEdit.Include(7, url, true))
            .map { Action.Organize(it) }, actions)
        ui.onNodeWithContentDescription("Close").performClick()
        ui.runOnIdle { screen.value = screen.value.copy(library = Library(queue = listOf(url))) }
        save.assert(hasStateDescription("Saved"))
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
