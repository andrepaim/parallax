package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.parallax.app.ui.Parallax
import org.junit.Rule
import org.junit.Test

class ArticleNamesDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun namesOpenSeparateSheetsAndRefreshDropsPreviousRanges() {
        val sentence = "OpenAI CEO Sam Altman visited London."
        val article = Article("https://example.org/news", "London meeting", "News", "", listOf(sentence, "Altman spoke."))
        val state = mutableStateOf(State(story = Story(article)))
        ui.setContent { Parallax(state.value) {} }
        ui.waitUntil(5000) {
            ui.onAllNodesWithText("Tap an underlined", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        fun inspect(text: String, part: String, name: String, kind: String) {
            val node = ui.onNodeWithText(text).performScrollTo()
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val point = layouts.first().getBoundingBox(text.indexOf(part) + 1).center
            node.performTouchInput { click(point) }
            ui.onNodeWithText(kind).assertIsDisplayed()
            ui.onNodeWithText(name).assertIsDisplayed()
            ui.onNodeWithContentDescription("Close").performClick()
        }
        inspect(sentence, "Sam", "Sam Altman", "Person")
        inspect(sentence, "OpenAI", "OpenAI", "Organization")
        inspect("Altman spoke.", "Altman", "Sam Altman", "Person")
        ui.runOnIdle { state.value = State(story = Story(article.copy(sentences = listOf("Done.")))) }
        ui.onNodeWithText("Done.").assertExists()
        ui.onNodeWithText("Tap an underlined", substring = true).assertDoesNotExist()
    }
}
