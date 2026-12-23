package dev.parallax.app

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class ReaderDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(value: String) = ui.onNodeWithText(value, substring = true)
    private fun tap(value: String) = text(value).performScrollTo().performClick()

    @Test fun selectClaimsAndAskOffline() {
        tap("Explore →")
        tap("The pilot will cost")
        text("may spend up to").performScrollTo().assertIsDisplayed()
        tap("Officials expect")
        text("Not found in reviewed text").performScrollTo().assertIsDisplayed()
        text("may spend up to").assertDoesNotExist()
        text("Ask").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("cost")
        tap("Ask Parallax")
        ui.waitUntil(5000) { ui.onAllNodesWithText("The saved reporting", substring = true)
            .fetchSemanticsNodes().isNotEmpty() }
        text("The saved reporting").performScrollTo().assertIsDisplayed()
    }

    @Test fun incomingShareRequiresReadAndRejectsMissingLink() {
        fun share(value: String) {
            ui.runOnUiThread {
                ui.activity.startActivity(Intent(ui.activity, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, value))
            }
        }
        share("See https://example.org/story.")
        ui.waitUntil(5000) { ui.onAllNodesWithText("https://example.org/story")
            .fetchSemanticsNodes().isNotEmpty() }
        text("Read article").assertExists()
        share("missing URL")
        ui.waitUntil(5000) { ui.onAllNodesWithText("No article link", substring = true)
            .fetchSemanticsNodes().isNotEmpty() }
        text("https://example.org/story").assertDoesNotExist()
    }
}
