package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.discovery.topic.*
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TodayDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val settings = ReaderSettings(startInToday = true)

    @Test fun optionalStartWorksOfflineAndSharesOverrideIt() {
        val state = mutableStateOf(State(settings = settings))
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(state.value) { actions.add(it) } }
        ui.onNodeWithText("Your topics").assertIsDisplayed()
        ui.onNodeWithText("Open an article").performClick()
        ui.onNodeWithContentDescription("Article link").assertExists()
        ui.onNodeWithText("Today").performScrollTo().performClick()
        ui.onNodeWithText("Open Library").performClick()
        ui.onNodeWithText("Followed topics").assertExists()
        ui.runOnIdle { state.value = state.value.copy(shareId = 1L, url = "https://example.org/article") }
        ui.onNodeWithContentDescription("Article link").assertTextContains("https://example.org/article")
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
    }

    @Test fun repeatedSharesDismissSettingsEvenForAnIdenticalAddress() {
        val state = mutableStateOf(State(shareId = 1L, settings = settings, url = "https://example.org/"))
        ui.setContent { Parallax(state.value) {} }
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithContentDescription("Back from settings").assertExists()
        ui.runOnIdle { state.value = state.value.copy(shareId = 2L) }
        ui.onNodeWithContentDescription("Article link").assertExists()
    }

    @Test fun aNewShareOverridesRestoredTodayWhileProcessResetAloneDoesNot() {
        val restore = androidx.compose.ui.test.junit4.StateRestorationTester(ui)
        var incoming = State(shareId = 1L, settings = settings)
        restore.setContent { Parallax(incoming) {} }
        ui.onNodeWithText("Today").performScrollTo().performClick()
        ui.onNodeWithText("Your topics").assertExists()
        incoming = State(settings = settings)
        restore.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("Your topics").assertExists()
        incoming = State(settings = settings, shareId = 1760000000000L, url = "https://example.org/story")
        restore.emulateSavedInstanceStateRestore()
        ui.onNodeWithContentDescription("Article link").assertExists()
    }

    @Test fun aSharedLinkWinsOnColdStart() {
        ui.setContent { Parallax(State(shareId = 1L, settings = settings, url = "https://example.org/")) {} }
        ui.onNodeWithContentDescription("Article link").assertExists()
        ui.onNodeWithText("Your topics").assertDoesNotExist()
    }

    @Test fun reviewingACorrectionAndStartingASearchAreSeparateActions() {
        val item = TopicItem("https://example.org/report", "Tax update", "Example", "2026-01-01",
            "b".repeat(64), "Possible correction", 1, 2)
        val topic = FollowedTopic("id", "taxes", "en", "US", 1, 1, listOf(item),
            listOf(TopicCheck(1, 1, 1, 0, false, item.date, item.date)))
        val state = mutableStateOf(State(settings = settings, follows = listOf(topic)))
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(state.value) { action ->
            actions.add(action)
            if (action is Action.MarkTopicRead) state.value = state.value.copy(
                follows = state.value.follows.markRead(action.item, action.read))
        } }
        ui.onNodeWithText("Mark read").performScrollTo().performClick()
        ui.onNodeWithText("All caught up", substring = true).assertExists()
        ui.onNodeWithText("Explore a topic").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf(Action.MarkTopicRead(item, true), Action.ExploreTopics), actions) }
    }
}
