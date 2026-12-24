package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.Parallax
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NotebookDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "notebook-device-test.db"
    private val quote = "The bridge  reopened at noon."
    private val article = Article("https://city.example/story", "Bridge repairs", "Journal", "",
        List(18) { "The work continued through day ${it + 1}." } + quote)
    private val highlight = Highlight(article.url, article.sentences.lastIndex, quote)

    @Test fun changedAndOriginalQuotesSurviveRestartAndRotationUntilDeleted() {
        context.deleteDatabase(name)
        try {
            val edited = highlight.copy(note = "My note\nLine two")
            val changed = highlight.copy(quote = "The bridge reopened in the evening.")
            History(context, name).use { db ->
                db.save(Story(article))
                db.organize(LibraryEdit.SaveHighlight(highlight))
                db.organize(LibraryEdit.SaveHighlight(edited))
                db.save(Story(article.copy(sentences = article.sentences.dropLast(1) + changed.quote)), archive = true)
                db.organize(LibraryEdit.SaveHighlight(changed))
                repeat(35) { db.save(Story(article.copy(url = "${article.url}/$it"))) }
            }
            History(context, name).use { db ->
                val entries = db.library().notebook(db.all())
                assertEquals(edited, entries.single { !it.current }.highlight)
                assertEquals(changed, entries.single { it.current }.highlight)
                db.organize(LibraryEdit.RemoveHighlight(edited))
                assertEquals(listOf(changed), db.library().highlights)
                db.remove(article.url)
                assertTrue(db.library().highlights.isEmpty())
                db.organize(LibraryEdit.SaveHighlight(highlight))
                assertTrue(db.library().highlights.isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun saveEditSearchJumpAndRemoveWithoutNetwork() {
        context.deleteDatabase(name)
        try {
            History(context, name).use { db ->
                val story = Story(article)
                db.save(story)
                val state = mutableStateOf(State(story = story, history = listOf(story)))
                ui.setContent {
                    Parallax(state.value) { action ->
                        state.value = when (action) {
                            is Action.Organize -> {
                                db.organize(action.edit)
                                state.value.copy(library = db.library())
                            }
                            Action.Home -> state.value.copy(story = null, openHighlight = null)
                            is Action.Open -> state.value.copy(story = action.story, openHighlight = action.highlight)
                            else -> error("Unexpected action $action")
                        }
                    }
                }
                ui.onNodeWithContentDescription("Reading options").performClick()
                tap("Highlight a sentence")
                val row = SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected) and hasClickAction()
                ui.onNode(row and hasText(quote)).performScrollTo().performClick()
                tap("Save highlight")
                tap("Highlighted · Add note")
                ui.onNode(hasSetTextAction()).performTextInput("Meeting agenda")
                tap("Save changes")
                ui.onNodeWithText("Highlighted · View note").assertExists()
                ui.onNodeWithContentDescription("Back to home").performClick()
                ui.onNodeWithText("Library").performClick()
                tap("Notebook")
                ui.onNode(hasSetTextAction()).performTextInput("unrelated")
                ui.onNodeWithText("No highlights match your search.").assertExists()
                ui.onNode(hasSetTextAction()).performTextReplacement("AGENDA")
                ui.onNodeWithText("Meeting agenda").assertExists()
                tap("Show in article")
                ui.onNodeWithText(quote).assertIsSelected().assertIsDisplayed()
                tap("Highlighted · View note")
                tap("Remove highlight")
                ui.onNodeWithText("Remove").performClick()
                ui.onNodeWithText("Highlighted · View note").assertDoesNotExist()
                ui.onNodeWithText(quote).assertExists()
                assertTrue(db.library().highlights.isEmpty())
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
