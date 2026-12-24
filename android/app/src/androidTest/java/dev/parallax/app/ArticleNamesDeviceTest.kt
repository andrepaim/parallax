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

        inspect(sentence, "Sam", "Sam Altman", "Person")
        inspect(sentence, "OpenAI", "OpenAI", "Organization")
        inspect("Altman spoke.", "Altman", "Sam Altman", "Person")
        ui.runOnIdle { state.value = State(story = Story(article.copy(sentences = listOf("Done.")))) }
        ui.onNodeWithText("Done.").assertExists()
        ui.onNodeWithText("Tap an underlined", substring = true).assertDoesNotExist()
    }

    private fun inspect(text: String, part: String, name: String, kind: String, count: Int? = null) {
        val node = ui.onNodeWithText(text).performScrollTo()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val point = layouts.first().getBoundingBox(text.indexOf(part) + 1).center
        node.performTouchInput { click(point) }
        ui.onNodeWithText(kind).assertIsDisplayed()
        ui.onNodeWithText(name).assertIsDisplayed()
        if (count != null) ui.onNodeWithText("$count mentions").assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
    }

    @Test fun companyAndConceptStayTappableWhenResearchIsIncomplete() {
        val lead = "In his first interview since reinstatement, Jensen Huang says Nvidia will be a frontier AI model company — and will rent, not sell, chips where questions exist."
        val body = "Nvidia is going to be a frontier AI model company, chief executive Jensen Huang said."
        val seed = Article("https://vectorwire.ai/story", "Huang: Nvidia Will Now Be a Frontier AI Model Company",
            "vectorwire.ai", "2026-12-22", listOf(lead, body))
        val partial = AnalysisStatus("Automatic analysis incomplete. Only unverified document links found. Publisher research unavailable.")
        val story = Story(seed, entities = listOf(EntityHint("Jensen Huang", listOf("Huang"), "Person")))
        ui.setContent { Parallax(State(story = story, analysis = mapOf(seed.url to partial))) {} }
        ui.waitUntil(5000) {
            ui.onAllNodesWithText("Tap an underlined", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText(partial.message).assertExists()
        inspect(lead, "Nvidia", "Nvidia", "Organization", 2)
        inspect(body, "AI", "AI", "Concept", 2)
        inspect(body, "Nvidia", "Nvidia", "Organization", 2)
    }
}
