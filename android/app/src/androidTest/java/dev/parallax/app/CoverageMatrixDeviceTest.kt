package dev.parallax.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.CoverageMatrix
import dev.parallax.app.ui.ParallaxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CoverageMatrixDeviceTest {
    @get:Rule val ui = createComposeRule()

    private fun render(story: Story, scale: Float = 1f, act: (Action) -> Unit = { error("Unexpected $it") }) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                ParallaxTheme {
                    Box(Modifier.width(312.dp)) { CoverageMatrix(story, act) {} }
                }
            }
        }
    }

    private fun button(description: String) = ui.onNodeWithContentDescription(description)
    private fun inspect(description: String) =
        button(description).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()

    @Test fun backRemainsAvailableIfTheRestoredStoryHasNoRows() {
        val story = Story(Article("", "Story", "Post", "", emptyList(), restricted = true))
        var closed = false
        ui.setContent { ParallaxTheme { CoverageMatrix(story, { error("Unexpected $it") }) { closed = true } } }
        ui.onNodeWithText("Gaps only").assertDoesNotExist()
        button("Back to saved version").performClick()
        ui.runOnIdle { assertEquals(true, closed) }
    }

    @Test fun sampleKeepsClaimNumbersAndExtraDetailsWhenFiltered() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val story = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        render(story)
        ui.onNodeWithText("Reports 1–2 of 4").assertIsDisplayed()
        button("Previous reports").assertIsNotEnabled()
        inspect("Claim 1, The Harbor Post, Original")
        ui.onNodeWithText(story.seed.sentences.first()).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        ui.onNodeWithText("Gaps only").performScrollTo().performClick().assertIsOn()
        ui.onNodeWithText("Which buses are free?").assertDoesNotExist()
        ui.onNodeWithText("What will it cost?").assertDoesNotExist()
        ui.onNodeWithText("Will ridership rise?").assertExists()
        ui.onNodeWithText("Extra details").assertExists()
        button("Detail 1, The Harbor Post, Not found").assertExists()
        button("Next reports").performClick()
        button("Next reports").assertIsNotEnabled()
        inspect("Claim 3, Bay Daily, Not found")
        ui.onNodeWithText("It could appear elsewhere.", substring = true).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        inspect("Detail 1, Bay Daily, Reported here")
        ui.onNodeWithText("Read sample report").performScrollTo().performClick()
        ui.onNodeWithText("Fictional source").assertIsDisplayed()
        ui.onNodeWithText("Express buses are excluded", substring = true).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        ui.onNodeWithText("Detail 1 · Reported here").assertExists()
        button("Close").performClick()
        button("Detail 1, Bay Daily, Reported here").assertIsDisplayed()
        ui.onNodeWithText("Gaps only").assertIsOn()
    }

    @Test fun uncertainAndUnassessedAreNotGaps() {
        val seed = Article("", "Fare vote", "Post", "", listOf("Fares will fall.", "The vote was unanimous."))
        val report = Article("https://example.org/vote", "Council meeting", "Ledger", "", listOf("The vote was close."))
        val story = Story(seed, listOf(report), listOf(
            Claim(0, listOf(Evidence(0, null, Relation.UNCLEAR))),
            Claim(1, emptyList())
        ))
        render(story)
        inspect("Claim 1, Ledger, Unclear")
        ui.onNodeWithText("no passage was saved", substring = true).assertExists()
        button("Close").performClick()
        inspect("Claim 2, Ledger, Not assessed")
        ui.onNodeWithText("no usable assessment", substring = true).assertExists()
        button("Close").performClick()
        ui.onNodeWithText("Gaps only").performScrollTo().performClick()
        ui.onNodeWithText("No explicit gaps recorded").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Reviewed claims").assertDoesNotExist()
        ui.onNodeWithText("Gaps only").performScrollTo().performClick()
        button("Claim 2, Ledger, Not assessed").assertExists()
    }

    @Test fun largeTextCanReachTheLastPublisherAndOpenTheExactSource() {
        val seed = Article("", "Travel", "Post", "", listOf("Every train is free.", "All stations are open."))
        val reports = List(12) { index ->
            Article("https://example.org/$index", "Rail report", "Regional transport bulletin $index", "",
                listOf("Só os trens locais são gratuitos.", "A estação $index está fechada."))
        }
        val story = Story(seed, reports, listOf(
            Claim(0, reports.indices.map { Evidence(it, 0, Relation.QUALIFIES) }),
            Claim(1, reports.indices.map { Evidence(it, 1, Relation.DISAGREES) })
        ))
        val actions = mutableListOf<Action>()
        render(story, scale = 2f) { actions.add(it) }
        ui.onNodeWithText("Report 1 of 13").assertIsDisplayed()
        repeat(reports.size) { button("Next reports").performClick() }
        button("Next reports").assertIsNotEnabled()
        button("Claim 1, Regional transport bulletin 11, Adds context").assertExists()
        inspect("Claim 2, Regional transport bulletin 11, Differs")
        ui.onNodeWithText(reports.last().sentences[1]).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Open source").performScrollTo().performClick()
        assertEquals(listOf(Action.Browse(reports.last().url)), actions)
        button("Close").performClick()
        button("Previous reports").performClick()
        ui.onNodeWithText("Report 12 of 13").assertIsDisplayed()
    }
}
