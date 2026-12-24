package dev.parallax.app

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ReaderDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private fun text(value: String) = ui.onNodeWithText(value, substring = true)
    private fun tap(value: String) = text(value).performScrollTo().performClick()

    private fun awaitText(value: String) {
        ui.waitUntil(5000) {
            ui.onAllNodesWithText(value, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun layoutOf(passage: SemanticsNodeInteraction): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        passage.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    @Test fun readingSizeAndVisibleExplanationWorkWithoutLongPress() {
        tap("Explore a sample story")
        val passage = text("The pilot will cost")
        passage.assertIsNotSelected()
        ui.onNodeWithContentDescription("Change reading size").performClick()
        tap("Standard")
        val standard = layoutOf(passage).layoutInput.style.fontSize
        ui.onNodeWithContentDescription("Change reading size").performClick()
        tap("Large")
        assertTrue(layoutOf(passage).layoutInput.style.fontSize > standard)
        ui.onNodeWithContentDescription("Change reading size").performClick()
        tap("Standard")
        ui.onNodeWithContentDescription("Reading options").performClick()
        val row = SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected) and hasClickAction()
        tap("Explain a passage")
        ui.onNodeWithText("Choose a passage").assertIsDisplayed()
        ui.onNode(row and hasText("The pilot will cost", substring = true)).performScrollTo().performClick()
        awaitText("Example explanation")
        tap("Done")
        passage.assertIsSelected().assertIsDisplayed()
        ui.onNodeWithContentDescription("Back to home").performClick()
        text("Explore a sample story").assertExists()
    }

    @Test fun coverageToolsReturnToTheSelectedClaimOffline() {
        tap("Explore a sample story")
        tap("The pilot will cost")
        tap("Coverage matrix")
        ui.onNodeWithContentDescription("Back to Compare").assertIsDisplayed()
        ui.onNodeWithText("Gaps only").performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Compare").assertIsSelected()
        text("Claim 2 of 3").assertExists()
        repeat(2) {
            val connections = text("Source connections")
            connections.performScrollTo().assertIsDisplayed().performClick()
            awaitText("Metro Ledger cites The Harbor Post")
            text("Metro Ledger cites The Harbor Post").performScrollTo().assertIsDisplayed()
            ui.onNodeWithContentDescription("Close").performClick()
            text("Claim 2 of 3").assertExists()
        }
        tap("Return to passage")
        text("The pilot will cost").assertIsSelected().assertIsDisplayed()
    }

    @Test fun selectClaimsAndAskOffline() {
        tap("Explore a sample story")
        text("How other sources put it").assertDoesNotExist()
        text("Express buses are excluded").assertDoesNotExist()
        tap("The pilot will cost")
        ui.onNodeWithText("Compare").assertIsSelected()
        text("may spend up to").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Next claim").performScrollTo().performClick()
        text("Officials expect").assertIsDisplayed()
        text("Not found in reviewed text").performScrollTo().assertIsDisplayed()
        text("may spend up to").assertDoesNotExist()
        ui.onNodeWithContentDescription("Previous claim").performScrollTo().performClick()
        text("may spend up to").assertExists()
        tap("Return to passage")
        ui.onNodeWithText("Article").assertIsSelected()
        text("The pilot will cost").assertIsSelected()
        text("may spend up to").assertDoesNotExist()
        ui.onNodeWithText("Ask").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("cost")
        ui.onNodeWithText("Compare").performClick()
        text("may spend up to").assertExists()
        ui.onNodeWithText("Ask").performClick()
        ui.onNode(hasSetTextAction()).assertTextContains("cost")
        tap("Ask Parallax")
        awaitText("The saved reporting")
        text("may spend up to").performScrollTo().assertIsDisplayed()
        tap("Which buses are free?")
        awaitText("Express buses are excluded")
        text("may spend up to").assertDoesNotExist()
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
        ui.onNodeWithContentDescription("Open link").assertIsEnabled()
        share("missing URL")
        ui.waitUntil(5000) { ui.onAllNodesWithText("No article link", substring = true)
            .fetchSemanticsNodes().isNotEmpty() }
        text("https://example.org/story").assertDoesNotExist()
    }

    @Test fun longPressExplainsTheSelectedSentenceInBothLanguagesOffline() {
        tap("Explore a sample story")
        text("The pilot will cost").performScrollTo().performTouchInput { longClick() }
        awaitText("Example explanation")
        tap("English")
        awaitText("The pilot is a trial")
        text("The pilot is a trial").performScrollTo().assertIsDisplayed()
        tap("Português")
        awaitText("O projeto piloto")
        tap("Simpler wording")
        awaitText("2 milhões de dólares no teste")
        text("2 milhões de dólares no teste").performScrollTo().assertIsDisplayed()
        tap("Done")
        text("Explain this passage").assertDoesNotExist()
    }

    @Test fun inlineNameAndAdditionalDetailsStaySeparateFromClaimSelection() {
        tap("Explore a sample story")
        awaitText("Tap an underlined")
        tap("The pilot will cost")
        text("may spend up to").assertExists()
        ui.onNodeWithText("Article").performClick()
        val passage = text("Starting July").performScrollTo()
        val layout = layoutOf(passage)
        val center = layout.getBoundingBox(layout.layoutInput.text.text.indexOf("Harbor") + 3).center
        passage.performTouchInput { click(center) }
        val firstMention = ui.onNode(SemanticsMatcher("Go to sentence 1") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == "Go to sentence 1"
        })
        firstMention.assertExists()
        tap("In other reports")
        text("monthly passenger counts").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Close").performClick()
        text("The pilot will cost").assertIsSelected()
        text("may spend up to").assertDoesNotExist()
        text("Express buses are excluded").assertDoesNotExist()
        passage.performScrollTo().performTouchInput { click(layout.getBoundingBox(3).center) }
        text("Express buses are excluded").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Article").performClick()
        tap("The pilot will cost")
        text("may spend up to").assertExists()
        ui.onNodeWithText("Article").performClick()
        passage.performScrollTo().performTouchInput { click(center) }
        firstMention.performScrollTo().performClick()
        text("Starting July").assertIsSelected()
        text("may spend up to").assertDoesNotExist()
        text("Express buses are excluded").assertDoesNotExist()
        ui.onNodeWithText("Compare").performClick()
        text("Express buses are excluded").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Overview").performClick()
        text("What else was reported?").assertExists()
        text("monthly passenger counts").performScrollTo().assertIsDisplayed()
    }
}
