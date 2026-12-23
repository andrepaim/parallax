package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PerspectiveRequestDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val actions = mutableListOf<Action>()
    private val screen = mutableStateOf(State())

    private fun tap(value: String) = ui.onNodeWithText(value).performScrollTo().performClick()

    private fun openComparison(connected: Boolean, restricted: Boolean = false): Story {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sample = edition(context.assets.open("edition.json").bufferedReader().use { it.readText() })
        val story = sample.copy(demo = false, perspectives = null,
            seed = sample.seed.copy(url = "https://example.org/story", restricted = restricted),
            sources = sample.sources.mapIndexed { i, source -> source.copy(url = "https://example.org/$i") })
        screen.value = State(story = story, connected = connected,
            catalog = ModelCatalog(listOf("default-model", "selected-model")),
            settings = ReaderSettings(preferredModel = "selected-model"))
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithText("Compare").performClick()
        tap("Perspectives")
        return story.copy(perspectives = sample.perspectives)
    }

    @Test fun olderStoryRequiresConfirmationAndSupportsCancelAndRetry() {
        val result = openComparison(true)
        tap("Analyze perspectives")
        ui.onNodeWithText("selected-model", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        assertTrue(actions.isEmpty())
        tap("Analyze perspectives")
        ui.onNodeWithText("Send and analyze").performClick()
        assertEquals(Action.AnalyzePerspectives, actions.single())
        ui.runOnIdle { screen.value = screen.value.copy(progress = "Analyzing perspectives…") }
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(Action.Cancel, actions.last())
        ui.runOnIdle { screen.value = screen.value.copy(progress = "", error = "Connection lost.") }
        ui.onNodeWithText("Connection lost.").assertExists()
        tap("Analyze perspectives")
        ui.onNodeWithText("Send and analyze").performClick()
        assertEquals(2, actions.count { it == Action.AnalyzePerspectives })
        ui.runOnIdle { screen.value = screen.value.copy(story = result, error = "") }
        ui.onNodeWithText("Saved analysis", substring = true).assertExists()
        tap("Analyze again")
        ui.onNodeWithText("replace the saved one", substring = true).assertExists()
        ui.onNodeWithText("Not now").performClick()
        ui.runOnIdle { screen.value = screen.value.copy(connected = false) }
        ui.onNodeWithText("Saved analysis", substring = true).assertExists()
        ui.onNodeWithText("Analyze again").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back to Compare").performClick()
        ui.onNodeWithText("Compare").assertIsSelected()
    }

    @Test fun savedPortugueseQuotationSurvivesAndroidParsingAndReopening() {
        val seed = Article("https://example.org/story", "Transporte público", "Jornal", "",
            listOf("Ana Silva disse: «O serviço pode melhorar»."))
        val report = seed.copy(url = "https://example.net/report", publisher = "Diário",
            sentences = listOf("Segundo Ana Silva, o serviço pode melhorar."))
        val story = Story(seed, listOf(report))
        val result = runBlocking {
            analyzePerspectives(story) { _, _ ->
                """{"voices":[{"name":"Ana Silva","mode":"QUOTE","articleIndex":-1,"sentenceIndex":0},
                      {"name":"Ana Silva","mode":"PARAPHRASE","articleIndex":0,"sentenceIndex":0}],
                    "language":[{"phrase":"pode melhorar","wording":"SPECULATION","articleIndex":0,"sentenceIndex":0}]}"""
            }
        }
        val restored = decodeStory(encodeStory(story.copy(perspectives = result)))
        assertEquals(listOf(VoiceMode.QUOTE, VoiceMode.PARAPHRASE), restored.perspectives!!.voices.map { it.mode })
        assertEquals(report.sentences.first(), restored.passage(result.language.single().ref))
        assertEquals("Uncertainty", restored.perspectiveSummary().single().title)
    }

    @Test fun signedOutRestrictedStoryShowsOnlyAccessibleHeadlines() {
        val story = openComparison(false, restricted = true)
        ui.onNodeWithText("Only accessible reports", substring = true).assertExists()
        ui.onNodeWithText(story.seed.title, substring = true).assertDoesNotExist()
        ui.onNodeWithText(story.sources.first().title, substring = true).assertExists()
        ui.onNodeWithText("Analyze perspectives").assertDoesNotExist()
        tap("Connect ChatGPT")
        ui.onNodeWithText("sent to OpenAI", substring = true).assertExists()
        assertTrue(actions.isEmpty())
    }
}
