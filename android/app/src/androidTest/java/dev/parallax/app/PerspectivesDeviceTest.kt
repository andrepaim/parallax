package dev.parallax.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.parallax.app.ui.Parallax
import dev.parallax.app.ui.ParallaxTheme
import dev.parallax.app.ui.PerspectivesPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PerspectivesDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()
    private fun button(description: String) = ui.onNodeWithContentDescription(description)
    private fun inspect(description: String) =
        button(description).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()

    private fun checkHighlight(text: String, phrase: String) {
        val node = ui.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val span = node.config[SemanticsProperties.Text].single().spanStyles.single()
        assertEquals(phrase, text.substring(span.start, span.end))
        assertEquals(text.lastIndexOf(phrase), span.start)
    }

    @Test fun offlineSampleShowsAllViewsAndReturnsToTheSelectedClaim() {
        val story = edition(ui.activity.assets.open("edition.json").bufferedReader().use { it.readText() })
        val state = mutableStateOf(State())
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                Box(Modifier.width(344.dp)) {
                    Parallax(state.value) { action ->
                        assertEquals(Action.Demo, action)
                        state.value = State(story = story)
                    }
                }
            }
        }
        tap("Explore a sample story")
        ui.onNodeWithText("The pilot will cost", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Compare").assertIsSelected()
        tap("Perspectives")
        ui.onNodeWithText("Common ground").performScrollTo().assertIsDisplayed()
        tap("3. Bay Daily · Sentence 6")
        ui.onNodeWithText(story.sources[1].sentences[5]).performScrollTo().assertIsDisplayed()
        tap("Read sample report")
        ui.onNodeWithText("Fictional source").assertIsDisplayed()
        button("Close").performClick()
        ui.onNodeWithText("Supporting text · Sentence 6").assertExists()
        button("Close").performClick()

        tap("Headlines")
        val original = ui.onNodeWithText(story.seed.title).performScrollTo().fetchSemanticsNode()
        val ledger = ui.onNodeWithText(story.sources[0].title).fetchSemanticsNode()
        assertTrue(original.boundsInRoot.right <= ledger.boundsInRoot.left)
        checkHighlight(story.sources[0].title, "$2 million")
        tap(story.sources[0].title)
        ui.onNodeWithText("Supporting text · Headline").assertIsDisplayed()
        button("Close").performClick()

        tap("Framing")
        ui.onNodeWithText("Reports 1–2 of 4").assertExists()
        button("Environmental, 1. The Harbor Post, No finding").assertHasNoClickAction()
        inspect("Economic, 1. The Harbor Post, Sentence 2")
        ui.onNodeWithText(story.seed.sentences[1]).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        button("Next reports").performScrollTo().performClick()
        inspect("Legal, 4. Council resolution, Sentence 1")
        ui.onNodeWithText(story.sources[2].sentences[0]).performScrollTo().assertIsDisplayed()
        button("Close").performClick()

        tap("Voices")
        button("Next reports").assertIsNotEnabled()
        inspect("Lena Ortiz, 3. Bay Daily, Paraphrase")
        ui.onNodeWithText(story.sources[1].sentences[4]).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        button("Previous reports").performScrollTo().performClick()
        button("Harbor Transit, 1. The Harbor Post, Mention").assertHasClickAction()
        inspect("Lena Ortiz, 2. Metro Ledger, Direct quote")
        ui.onNodeWithText(story.sources[0].sentences[3]).performScrollTo().assertIsDisplayed()
        button("Close").performClick()

        tap("Language")
        checkHighlight(story.seed.sentences[2], "expect Saturday ridership to rise 20%")
        tap("Qualified estimate")
        ui.onNodeWithText("Supporting text · Sentence 3").assertIsDisplayed()
        ui.onNode(hasText(story.seed.sentences[2]) and !hasClickAction()).performScrollTo().assertIsDisplayed()
        button("Close").performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Compare").assertIsSelected()
        ui.onNodeWithText("The council capped spending", substring = true).assertExists()
        tap("Show in article")
        ui.onNodeWithText("The pilot will cost", substring = true).assertIsSelected().assertIsDisplayed()
    }

    @Test fun largeTypePreservesPortuguesePhrasesAndLinksToTheRightOriginal() {
        val seed = Article("", "Tarifa de ônibus", "Jornal", "", listOf("O conselho votou ontem."))
        val headline = "Transporte em alta pode mudar os horários das linhas municipais de ônibus"
        val sentence = "O poder público pode rever os horários."
        val source = Article("https://example.org/linhas", headline, "Notícias de São Paulo", "", listOf(sentence))
        val ref = PassageRef(0, 0)
        val findings = Perspectives(
            listOf(HeadlineFocus(0, "linhas municipais", Angle.SOCIAL)),
            listOf(FrameFinding(Angle.POLITICAL, ref)), emptyList(),
            listOf(LanguageFinding("pode", Wording.SPECULATION, ref))
        )
        val actions = mutableListOf<Action>()
        val story = Story(seed, listOf(source), perspectives = findings)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                ParallaxTheme {
                    Box(Modifier.width(312.dp)) {
                        PerspectivesPage(State(story = story), { actions.add(it) }, {}, {})
                    }
                }
            }
        }
        tap("Headlines")
        ui.onNodeWithText("No emphasis identified.").assertExists()
        ui.onNodeWithText(headline).performScrollTo().assertIsDisplayed()
        checkHighlight(headline, "linhas municipais")
        tap("Open original")
        tap("Framing")
        ui.onNodeWithText("Report 1 of 2").performScrollTo().assertIsDisplayed()
        button("Next reports").performScrollTo().performClick()
        inspect("Political, 2. Notícias de São Paulo, Sentence 1")
        ui.onNodeWithText(sentence).performScrollTo().assertIsDisplayed()
        tap("Open original")
        button("Close").performClick()
        tap("Voices")
        ui.onNodeWithText("No voices were identified in the reviewed text.").assertExists()
        tap("Language")
        ui.onNodeWithText("No wording examples identified.").assertExists()
        checkHighlight(sentence, "pode")
        assertEquals(listOf(Action.Browse(source.url), Action.Browse(source.url)), actions)
    }
}
