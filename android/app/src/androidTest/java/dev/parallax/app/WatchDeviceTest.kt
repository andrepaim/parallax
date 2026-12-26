package dev.parallax.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.parallax.app.discovery.topic.*
import dev.parallax.app.ui.ParallaxTheme
import dev.parallax.app.ui.WatchControls
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class WatchDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun backgroundRequestsNeedTheExactPageAndConfirmation() {
        val actions = mutableListOf<Action>()
        val item = TopicItem("https://example.org/roads", "New highway", "Example", "2026-01-01",
            "a".repeat(64), "New report", 1, 1)
        val topic = FollowedTopic("id", "roads", "en", "US", 1, 1, listOf(item),
            listOf(TopicCheck(1, 1, 1, 0, false, item.date, item.date)))
        ui.setContent {
            ParallaxTheme {
                androidx.compose.foundation.layout.Column { WatchControls(topic) { actions.add(it) } }
            }
        }
        ui.onNodeWithText("Check for corrections").performClick()
        ui.onNodeWithText(item.title).performClick()
        ui.onNodeWithText(item.url).assertExists()
        ui.onNodeWithText("Cancel").performClick()
        ui.runOnIdle { assertTrue(actions.isEmpty()) }
        ui.onNodeWithText(item.title).performClick()
        ui.onNodeWithText("Allow checks").performClick()
        ui.runOnIdle { assertEquals(Action.WatchTopic("id", item.url, false), actions.single()) }
    }
}
