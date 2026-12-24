package dev.parallax.app

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.parallax.app.ui.Inter
import dev.parallax.app.ui.Newsreader
import dev.parallax.app.ui.Parallax
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppearanceDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    private fun styleOf(text: String) = mutableListOf<TextLayoutResult>().let { layouts ->
        ui.onNodeWithText(text, substring = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        layouts.first().layoutInput.style
    }

    private fun assertBarContrast(dark: Boolean) = ui.runOnIdle {
        val window = ui.activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertEquals(!dark, bars.isAppearanceLightStatusBars)
        assertEquals(!dark, bars.isAppearanceLightNavigationBars)
    }

    @Test fun livePreviewMatchesTheArticleAndQuickSizeControlKeepsTheOtherChoices() {
        val sentence = "The council approved the new timetable on Friday."
        val story = Story(Article("https://example.org", "New timetable", "Post", "", listOf(sentence)))
        val screen = mutableStateOf(State(story = story))
        ui.setContent {
            Parallax(screen.value) { action ->
                check(action is Action.UpdateSettings)
                screen.value = screen.value.copy(settings = action.settings)
            }
        }
        val original = styleOf(sentence)
        assertEquals(Newsreader, original.fontFamily)
        assertEquals(20.sp, original.fontSize)
        assertEquals(30.sp, original.lineHeight)
        ui.onNodeWithContentDescription("Reading options").performClick()
        tap("Settings")
        tap("Light")
        assertBarContrast(false)
        tap("Dark")
        assertBarContrast(true)
        tap("Device")
        assertBarContrast(ui.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES)
        tap("Large")
        tap("Sans serif")
        tap("Compact")
        val preview = "The first ferry"
        assertEquals(31.sp, styleOf(preview).lineHeight)
        tap("Relaxed")
        val sample = styleOf(preview)
        assertEquals(Inter, sample.fontFamily)
        assertEquals(24.sp, sample.fontSize)
        assertEquals(41.sp, sample.lineHeight)
        ui.onNodeWithContentDescription("Back from settings").performClick()
        ui.onNodeWithText("Article").assertIsSelected()
        val article = styleOf(sentence)
        assertEquals(sample.fontFamily, article.fontFamily)
        assertEquals(sample.fontSize, article.fontSize)
        assertEquals(sample.lineHeight, article.lineHeight)
        ui.onNodeWithContentDescription("Change reading size").performClick()
        tap("Standard")
        val resized = styleOf(sentence)
        assertEquals(Inter, resized.fontFamily)
        assertEquals(20.sp, resized.fontSize)
        assertEquals(35.sp, resized.lineHeight)
    }

    @Test fun previousSizeAndExplanationSettingsSurviveUpgradeAndUnknownAppearanceValues() {
        val file = "test-appearance"
        val context = ui.activity
        val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            preferences.edit().clear().putString("model", "chosen").putBoolean("largeText", true)
                .putString("language", "PORTUGUESE").putBoolean("simplerWording", true).apply()
            val old = ReaderSettings("chosen", true, ExplanationLanguage.PORTUGUESE, true)
            assertEquals(old, SettingsStore(preferences).load())
            val changed = old.copy(appearance = Appearance.DARK, typeface = ArticleTypeface.SANS_SERIF,
                lineSpacing = LineSpacing.RELAXED)
            SettingsStore(preferences).save(changed)
            assertEquals(changed, SettingsStore(preferences).load())
            preferences.edit().putString("appearance", "unknown").putInt("typeface", 17)
                .putString("lineSpacing", "unknown").apply()
            assertEquals(old, SettingsStore(preferences).load())
        } finally {
            context.deleteSharedPreferences(file)
        }
    }
}
