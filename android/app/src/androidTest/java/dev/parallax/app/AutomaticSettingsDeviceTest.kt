package dev.parallax.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AutomaticSettingsDeviceTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val screen = mutableStateOf(State(
        connected = true,
        catalog = ModelCatalog(listOf("first", "chosen")),
        settings = ReaderSettings(preferredModel = "chosen")
    ))

    private fun openSettings() {
        ui.setContent {
            Parallax(screen.value) { action ->
                when (action) {
                    is Action.UpdateSettings -> screen.value = screen.value.copy(settings = action.settings)
                    Action.RefreshModels -> Unit
                    else -> error("Unexpected action: $action")
                }
            }
        }
        ui.onNodeWithContentDescription("Settings").performClick()
    }

    private fun tap(label: String) = ui.onNodeWithText(label).performScrollTo().performClick()

    private fun expect(options: AutoAnalysis) = ui.runOnIdle {
        assertEquals(ReaderSettings(preferredModel = "chosen", automatic = options), screen.value.settings)
    }

    @Test fun onlyConfirmationOptsInAndAllTasksAreSelectedByDefault() {
        openSettings()
        ui.onNodeWithText("Analyze new links").assertIsOff()
        tap("Analyze new links")
        ui.onNodeWithText("uses chosen and counts toward your plan", substring = true).assertExists()
        ui.onNodeWithText("up to 8 others", substring = true).assertExists()
        tap("Compare coverage")
        ui.onNodeWithText("Perspectives").assertIsOff()
        tap("Not now")
        expect(AutoAnalysis())
        tap("Analyze new links")
        tap("Turn on")
        expect(AutoAnalysis(enabled = true))
        ui.onNodeWithText("Analyze new links").assertIsOn()
    }

    @Test fun independentTasksAndComparisonDependencySurviveSwitchingOffAndOn() {
        openSettings()
        tap("Analyze new links")
        tap("Publisher profiles")
        tap("Turn on")
        val selected = AutoAnalysis(enabled = true, publishers = false)
        expect(selected)
        tap("Compare coverage")
        expect(selected.copy(compare = false, perspectives = false))
        tap("Perspectives")
        expect(selected)
        tap("Perspectives")
        tap("Find primary sources")
        val compareOnly = selected.copy(documents = false, perspectives = false)
        expect(compareOnly)
        tap("Analyze new links")
        expect(compareOnly.copy(enabled = false))
        tap("Analyze new links")
        tap("Turn on")
        expect(compareOnly)
        tap("Compare coverage")
        expect(compareOnly.copy(enabled = false, compare = false))
        tap("Analyze new links")
        ui.onNodeWithText("Turn on").assertIsNotEnabled()
        tap("Publisher profiles")
        tap("Turn on")
        expect(compareOnly.copy(compare = false, publishers = true))
    }

    @Test fun upgradesStayManualAndOnlySavedChoicesRunAfterRestart() {
        val file = "test-automatic-settings"
        val preferences = ui.activity.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            preferences.edit().clear().putString("model", "chosen").putString("appearance", "DARK").apply()
            val old = ReaderSettings(preferredModel = "chosen", appearance = Appearance.DARK)
            assertEquals(old, SettingsStore(preferences).load())
            val options = AutoAnalysis(enabled = true, perspectives = false, publishers = false)
            val updated = old.copy(automatic = options)
            SettingsStore(preferences).save(updated)
            assertEquals(updated, SettingsStore(preferences).load())
            val paused = updated.copy(automatic = options.copy(enabled = false))
            SettingsStore(preferences).save(paused)
            assertEquals(paused, SettingsStore(preferences).load())

            preferences.edit().putBoolean("autoEnabled", true).putBoolean("autoPerspectives", true)
                .remove("autoCompare").putInt("autoDocuments", 1).apply()
            assertEquals(paused.copy(automatic = options.copy(enabled = false, compare = false, documents = false)),
                SettingsStore(preferences).load())
        } finally {
            ui.activity.deleteSharedPreferences(file)
        }
    }
}
