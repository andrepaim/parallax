package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.discovery.topic.Explore
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExploreDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun searchNeedsFreshReviewEvenWhenOrdinaryRequestsAreAllowed() {
        val state = mutableStateOf(State(connected = true, settings = ReaderSettings(requests = RequestConsent.ALLOWED)))
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(state.value) {
            if (it == Action.ExploreTopics) state.value = state.value.copy(explore = Explore(1))
            else if (it is Action.EditTopic) state.value = state.value.copy(explore = state.value.explore?.copy(draft = it.draft))
            else actions.add(it)
        } }
        ui.onNodeWithText("Explore a topic").performScrollTo().performClick()
        ui.onNodeWithText("Public question or topic").performTextInput("Bus fares")
        ui.onNodeWithText("Review search").performScrollTo().performClick()
        ui.onNodeWithText("Search this topic?").assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertTrue(actions.isEmpty())
        ui.onNodeWithText("Review search").performScrollTo().performClick()
        ui.onNodeWithText("Start search").performClick()
        ui.runOnIdle { assertEquals("Bus fares", (actions.single() as Action.SearchTopic).query.phrase) }
    }
}
