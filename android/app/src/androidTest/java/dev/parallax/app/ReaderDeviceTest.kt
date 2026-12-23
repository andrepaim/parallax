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

    @Test fun longPressExplainsTheSelectedSentenceInBothLanguagesOffline() {
        tap("Explore →")
        text("The pilot will cost").performScrollTo().performTouchInput { longClick() }
        ui.onNodeWithText("English").performClick()
        ui.onNodeWithText("Explain").performClick()
        text("The pilot is a trial").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Português").performClick()
        ui.onNodeWithText("Simpler wording").performClick()
        ui.onNodeWithText("Explain").performClick()
        text("2 milhões de dólares no teste").performScrollTo().assertIsDisplayed()
        tap("Done")
        text("Explain this passage").assertDoesNotExist()
    }

    @Test fun inlineNameAndAdditionalDetailsStaySeparateFromClaimSelection() {
        tap("Explore →")
        ui.waitUntil(5000) { ui.onAllNodesWithText("Tap an underlined", substring = true)
            .fetchSemanticsNodes().isNotEmpty() }
        tap("The pilot will cost")
        text("may spend up to").assertExists()
        val passage = text("Starting July").performScrollTo()
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        passage.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.first()
        val center = layout.getBoundingBox(layout.layoutInput.text.text.indexOf("Harbor") + 3).center
        passage.performTouchInput { click(center) }
        text("Go to sentence 1").assertExists()
        text("monthly passenger counts").performScrollTo().assertIsDisplayed()
        tap("Done")
        text("may spend up to").assertExists()
        text("Express buses are excluded").assertDoesNotExist()
        passage.performScrollTo().performTouchInput { click(layout.getBoundingBox(3).center) }
        text("Express buses are excluded").performScrollTo().assertIsDisplayed()
        tap("The pilot will cost")
        text("may spend up to").assertExists()
        passage.performScrollTo().performTouchInput { click(center) }
        tap("Go to sentence 1")
        text("may spend up to").assertDoesNotExist()
        text("Express buses are excluded").performScrollTo().assertIsDisplayed()
        text("Overview").performClick()
        text("What am I missing?").assertExists()
        text("monthly passenger counts").performScrollTo().assertIsDisplayed()
    }
}
