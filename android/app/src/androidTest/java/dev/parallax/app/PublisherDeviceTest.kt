package dev.parallax.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PublisherDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val state = mutableStateOf(State())
    private val actions = mutableListOf<Action>()

    private fun start(story: Story, scale: Float = 1f) {
        state.value = State(story = story, connected = !story.demo,
            catalog = ModelCatalog(listOf("first-model", "profile-model")),
            settings = ReaderSettings(preferredModel = "profile-model"))
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                Box(Modifier.width(332.dp)) {
                    Parallax(state.value) { actions.add(it) }
                }
            }
        }
    }

    private fun tap(value: String) = ui.onNodeWithText(value).performScrollTo().assertIsDisplayed().performClick()
    private fun button(value: String) = ui.onNodeWithContentDescription(value).performClick()
    private fun awaitGraph() {
        ui.waitUntil(5_000) {
            ui.onAllNodesWithContentDescription("Source network").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun offlineMastheadsReportsAndLinksShareOneSourcesPage() {
        val sample = edition(ui.activity.assets.open("edition.json").bufferedReader().use { it.readText() })
        start(sample)
        ui.onNodeWithText("Compare").performClick()
        tap("Sources")
        tap("1. The Harbor Post")
        tap("Publisher profile")
        ui.onNodeWithText("Research publisher").assertDoesNotExist()
        ui.onNodeWithText("Unknown").assertExists()
        tap("Owner")
        ui.onNodeWithText("“The Harbor Post is owned by Harbor Press Group.”").assertExists()
        button("Close")
        tap("Change publisher")
        tap("Bay Daily")
        ui.onNodeWithText("This example includes mastheads", substring = true).assertExists()
        button("Back from publisher profiles")
        tap("3. Bay Daily")
        tap("Read sample report")
        ui.onNodeWithText("Fictional source").assertExists()
        ui.onNodeWithText("Express buses are excluded", substring = true).assertExists()
        ui.onAllNodesWithContentDescription("Close").onLast().performClick()
        button("Close")

        awaitGraph()
        ui.onNodeWithContentDescription("Inspect Metro Ledger").performScrollTo()
            .assertHeightIsAtLeast(48.dp).performClick()
        tap("Publisher profile")
        ui.onNodeWithText("Metro Ledger").assertExists()
        tap("Owner")
        ui.onNodeWithText("“Metro Ledger is owned by Harbor Press Group.”").assertExists()
        button("Close")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        awaitGraph()
        tap("Citation · Shared owner")
        ui.onNodeWithText("Metro Ledger cites The Harbor Post").assertExists()
        ui.onNodeWithText(sample.sources[0].sentences[1], substring = true).assertExists()
        ui.onNodeWithText("Shared owner · Harbor Press Group").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("“Metro Ledger is owned by Harbor Press Group.”").performScrollTo().assertIsDisplayed()
        button("Close")
        button("Back to Compare")
        ui.onNodeWithText("Compare").assertIsSelected()
        assertTrue(actions.isEmpty())
    }

    @Test fun eachLookupNeedsConsentAndKeepsPriorCitationsOnCancelOrError() {
        val seed = Article("https://example.org/article", "Tarifa", "example.org", "", listOf("O conselho votou ontem."))
        val finding = PublisherFinding(PublisherField.OWNER, "Grupo Vale", "O jornal pertence ao Grupo Vale.",
            "https://example.org/sobre", "Sobre o jornal", null)
        val profile = PublisherProfile(seed.publisher, listOf(finding))
        start(Story(seed, profiles = listOf(profile)))
        ui.onNodeWithText("Compare").performClick()
        tap("Sources")
        tap("1. example.org")
        tap("Publisher profile")
        tap("Research again")
        ui.onNodeWithText("profile-model", substring = true).assertExists()
        ui.onNodeWithText("replace the saved", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertTrue(actions.isEmpty())
        tap("Research again")
        ui.onNodeWithText("Send and research").performClick()
        assertEquals(Action.ResearchPublisher(seed.publisher), actions.single())
        ui.runOnIdle { state.value = state.value.copy(progress = "Checking publisher sources…") }
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.Cancel, actions.last())
        ui.runOnIdle { state.value = state.value.copy(progress = "", error = "No readable profile pages.") }
        ui.onNodeWithText("No readable profile pages.").assertExists()
        tap("Research again")
        ui.onNodeWithText("Send and research").performClick()
        assertEquals(2, actions.count { it is Action.ResearchPublisher })
        ui.runOnIdle { state.value = state.value.copy(connected = false, error = "") }
        tap("Owner")
        ui.onNodeWithText("“O jornal pertence ao Grupo Vale.”").assertExists()
        tap("Open source")
        assertEquals(Action.Browse(finding.url), actions.last())
        button("Close")
        tap("Connect ChatGPT")
        ui.onNodeWithText("sent to OpenAI", substring = true).assertExists()
    }

    @Test fun graphLineAndTextAlternativeShowBothMatchingPassagesAtLargeType() {
        val phrase = "Os motoristas receberam treinamento especial para orientar os passageiros durante os primeiros dias de operação."
        val seed = Article("https://example.org/a", "Transporte", "example.org", "", listOf("Segundo a Reuters, houve um atraso.", phrase))
        val report = Article("https://example.net/b", "Ônibus", "example.net", "", listOf("Reuters reported a delay.", phrase))
        start(Story(seed, listOf(report)), 1.6f)
        ui.onNodeWithText("Compare").performClick()
        tap("Sources")
        awaitGraph()
        ui.onNodeWithContentDescription("Source network").performScrollTo().performTouchInput { click(center) }
        ui.onNodeWithText("Both credit Reuters").assertExists()
        tap("“Reuters reported a delay.”")
        assertEquals(Action.Browse(report.url), actions.single())
        button("Close")
        tap("Shared agency credit · Shared wording")
        ui.onNodeWithText("Shared wording").performScrollTo().assertIsDisplayed()
        ui.onAllNodesWithText("“$phrase”").assertCountEquals(2)
    }
}
