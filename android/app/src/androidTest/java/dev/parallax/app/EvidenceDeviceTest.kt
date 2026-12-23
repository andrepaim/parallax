package dev.parallax.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EvidenceDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val actions = mutableListOf<Action>()

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()
    private fun awaitText(text: String) {
        ui.waitUntil(5_000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun open(story: Story, scale: Float = 1f) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                Box(Modifier.width(344.dp)) {
                    Parallax(State(story = story, connected = !story.demo)) { actions.add(it) }
                }
            }
        }
    }

    @Test fun offlineSampleOpensTheExactEvidenceAndReturnsToTheSelectedGap() {
        val sample = edition(ui.activity.assets.open("edition.json").bufferedReader().use { it.readText() })
        open(sample)
        val label = "Evidence · Primary record disputes"
        awaitText(label)
        tap(label)
        ui.onNodeWithText("Evidence quality").assertIsDisplayed()
        awaitText("Claim 1 of 3")
        ui.onNodeWithText(sample.sources[2].sentences[0]).performScrollTo().assertIsDisplayed()
        tap("Read sample · Council resolution")
        ui.onNodeWithText("Fictional source").assertIsDisplayed()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithContentDescription("Back to reader").performClick()
        ui.onNodeWithText("Article").assertIsSelected()

        ui.onNodeWithText("Compare").performClick()
        tap("Evidence quality")
        awaitText("Claim 1 of 3")
        ui.onNodeWithContentDescription("Next claim").performScrollTo().performClick()
        ui.onNodeWithText(sample.seed.sentences[1]).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Primary record qualifies").assertExists()
        ui.onNodeWithContentDescription("Back to reader").performClick()
        ui.onNodeWithText("Compare").assertIsSelected()

        ui.onNodeWithText("Overview").performClick()
        tap("Evidence gaps")
        awaitText("Conflicting evidence")
        ui.onNodeWithText("Perspective worth seeking").performScrollTo().assertIsDisplayed()
        ui.onNodeWithContentDescription("Next claim").performScrollTo().performClick()
        ui.onNodeWithText("Single-source support").assertExists()
        tap("Find more evidence")
        ui.onNodeWithText("Selected claim").assertIsDisplayed()
        ui.onNodeWithText(sample.seed.sentences[1]).assertIsDisplayed()
        ui.onNodeWithText("Fictional example · Saved on this device").assertExists()
        ui.onNodeWithContentDescription("Back from primary sources").performClick()
        awaitText("Claim 2 of 3")
        ui.onNodeWithContentDescription("Back to Overview").performClick()
        ui.onNodeWithText("Overview").assertIsSelected()
        assertTrue(actions.isEmpty())
    }

    @Test fun portugueseClaimAtLargeTypeTargetsOriginalIndexOnlyAfterDisclosure() {
        val seed = Article("https://example.org/", "Orçamento", "example.org", "2024-01-01",
            listOf("O projeto foi aprovado.", "Segundo uma fonte anônima, a obra custará R$ 5 milhões."))
        val source = Article("https://example.net/report", "Projeto", "example.net", "2024-01-02",
            listOf("O orçamento ainda não foi definido."))
        open(Story(seed, listOf(source), listOf(Claim(1, listOf(Evidence(0, 0, Relation.DISAGREES))))), 1.6f)
        ui.onNodeWithText("Overview").performClick()
        tap("Evidence gaps")
        awaitText("Anonymous sourcing")
        ui.onNodeWithText("Figures to verify").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(source.sentences.first()).performScrollTo().assertIsDisplayed()
        tap("Open example.net")
        assertEquals(listOf(Action.Browse(source.url)), actions)
        tap("Find more evidence")
        ui.onNodeWithText("Primary sources").assertIsDisplayed()
        ui.onNodeWithText(seed.sentences[1]).assertExists()
        tap("Find more evidence")
        ui.onNodeWithText("the selected claim", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertEquals(1, actions.size)
        tap("Find more evidence")
        ui.onNodeWithText("Search and compare").performClick()
        assertEquals(Action.FindDocuments(1), actions.last())
    }
}
