package dev.parallax.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.Parallax
import dev.parallax.app.ui.RequestConfirmation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SettingsDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val screen = mutableStateOf(State())
    private var refreshes = 0

    private fun start() {
        ui.setContent {
            Parallax(screen.value) { action ->
                when (action) {
                    is Action.UpdateSettings -> screen.value = screen.value.copy(settings = action.settings)
                    Action.RefreshModels -> refreshes++
                    else -> error("Unexpected action: $action")
                }
            }
        }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    @Test fun selectRefreshAndClearAnUnavailableModel() {
        screen.value = State(connected = true, catalog = ModelCatalog(listOf("first", "second")))
        start()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Automatic").assertIsSelected()
        tap("second")
        ui.onNodeWithText("second").assertIsSelected()
        tap("Refresh models")
        ui.runOnIdle {
            assertEquals(2, refreshes)
            assertEquals("second", screen.value.settings.preferredModel)
            screen.value = screen.value.copy(catalog = ModelCatalog(listOf("first"), error = "Offline"))
        }
        ui.onNodeWithText("Couldn’t refresh models. Offline").assertExists()
        ui.onNodeWithText("Your saved model, second, is unavailable. Parallax is using first.").assertExists()
        ui.onNodeWithText("first").assertIsSelected()
        tap("Automatic")
        ui.onNodeWithText("Automatic").assertIsSelected()
        ui.runOnIdle {
            assertEquals("", screen.value.settings.preferredModel)
            screen.value = State(connected = true)
        }
        ui.onNodeWithText("No models are available for this account.").assertExists()
        ui.onNodeWithText("first").assertDoesNotExist()
    }

    @Test fun signedOutReaderCanChangeDefaultsAndReturnToTheSameDraft() {
        screen.value = State(story = Story(Article("https://example.org", "Story", "Post", "",
            listOf("The pilot will cost the city $2 million."))))
        start()
        ui.onNodeWithText("Ask").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("cost")
        ui.onNodeWithContentDescription("Reading options").performClick()
        tap("Settings")
        ui.onNodeWithText("Refresh models").assertDoesNotExist()
        tap("Large")
        tap("Português")
        tap("Simpler wording")
        ui.onNodeWithContentDescription("Back from settings").performClick()
        ui.onNodeWithText("Ask").assertIsSelected()
        ui.onNode(hasSetTextAction()).assertTextContains("cost")
        ui.onNodeWithText("Article").performClick()
        ui.onNodeWithText("The pilot will cost", substring = true).performScrollTo().performTouchInput { longClick() }
        ui.onNodeWithText("Português").assertIsSelected()
        ui.onNodeWithText("Simpler wording").assertIsSelected()
        ui.runOnIdle {
            assertEquals(0, refreshes)
            assertEquals(true, screen.value.settings.largeText)
        }
    }

    @Test fun preferencesSurviveReopeningWithoutStoringAccountData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "test-settings"
        val preferences = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        try {
            assertFalse(SettingsStore(preferences).load().startInToday)
            val saved = ReaderSettings("chosen", true, ExplanationLanguage.PORTUGUESE, true,
                requests = RequestConsent.ALLOWED, startInToday = true)
            SettingsStore(preferences).save(saved)
            assertEquals(saved, SettingsStore(preferences).load())
            preferences.edit().putString("language", "unknown").putString("requests", "unknown")
                .putString("startInToday", "true").apply()
            assertFalse(SettingsStore(preferences).load().startInToday)
            assertEquals(RequestConsent.UNDECIDED, SettingsStore(preferences).load().requests)
            assertEquals(ExplanationLanguage.DEVICE, SettingsStore(preferences).load().language)
            SettingsStore(preferences).save(ReaderSettings())
            assertEquals(ReaderSettings(), SettingsStore(preferences).load())
        } finally { context.deleteSharedPreferences(file) }
    }

    @Test fun twoReadersShareConfirmationChangesAndAccountResets() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val preferences = SettingsStore(app.getSharedPreferences("parallax-settings", Context.MODE_PRIVATE))
        val original = preferences.load()
        ui.runOnIdle {
            val first = ViewModelStore()
            val second = ViewModelStore()
            try {
                val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
                val a = ViewModelProvider(first, factory)[ReaderModel::class.java]
                val b = ViewModelProvider(second, factory)[ReaderModel::class.java]
                a.act(Action.UpdateSettings(original.copy(requests = RequestConsent.ALLOWED)))
                assertEquals(RequestConsent.ALLOWED, b.state.value.settings.requests)
                b.act(Action.UpdateSettings(original.copy(requests = RequestConsent.EACH_TIME)))
                assertEquals(RequestConsent.EACH_TIME, a.state.value.settings.requests)
                b.act(Action.UpdateSettings(original.copy(requests = RequestConsent.ALLOWED)))
                // Exercise the preference reset used on disconnect without touching the account.
                a.act(Action.UpdateSettings(original.copy(requests = RequestConsent.UNDECIDED)))
                assertEquals(RequestConsent.UNDECIDED, b.state.value.settings.requests)
            } finally {
                first.clear()
                second.clear()
                preferences.save(original)
            }
        }
    }

    @Test fun permissionGrantedElsewhereDoesNotSendAnOpenPrompt() {
        var sent = false
        ui.setContent {
            RequestConfirmation(screen.value, {}, "Compare", "Confirm this request", "Send",
                dismiss = {}, send = { sent = true })
        }
        ui.onNodeWithText("Confirm this request").assertExists()
        ui.runOnIdle { screen.value = State(settings = ReaderSettings(requests = RequestConsent.ALLOWED)) }
        ui.onNodeWithText("Confirm this request").assertExists()
        ui.runOnIdle { assertEquals(false, sent) }
    }
}
