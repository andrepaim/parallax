package dev.parallax.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.parallax.app.ui.AboutParallax
import dev.parallax.app.ui.Parallax
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class UpdatesDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val info = context.packageManager.getPackageInfo(context.packageName, 0)

    @Test fun settingsShowsInstalledBuildAndLinksToItsReleaseWhenSignedOut() {
        val actions = mutableListOf<Action>()
        ui.setContent { Parallax(State()) { actions.add(it) } }
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("About Parallax").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Version ${info.versionName} · Build ${info.longVersionCode}").assertExists()
        ui.onNodeWithText("Check for updates").performScrollTo().assertIsEnabled()
        ui.onNodeWithText("Release notes").performScrollTo().performClick()
        assertEquals(Action.Browse("https://github.com/andrepaim/parallax/releases/tag/android-v${info.versionName}"), actions.single())
    }

    @Test fun onlyManualChecksRunAndFailureCanBeRetriedWithoutAnAccount() {
        var checks = 0
        val pending = CompletableDeferred<String>()
        val actions = mutableListOf<Action>()
        ui.setContent {
            ParallaxTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AboutParallax({ actions.add(it) }) {
                        when (++checks) {
                            1 -> pending.await()
                            2 -> info.versionName!!
                            else -> "99.0.0-alpha.10"
                        }
                    }
                }
            }
        }
        val button = ui.onNodeWithText("Check for updates")
        ui.runOnIdle { assertEquals(0, checks) }
        button.performScrollTo().performClick()
        ui.onNodeWithText("Checking GitHub for updates…").assertExists()
        button.assertIsNotEnabled()
        ui.runOnIdle { pending.completeExceptionally(IOException("Offline")) }
        ui.onNodeWithText("Couldn’t check for updates", substring = true).assertExists()
        button.performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("You’re up to date.").assertExists()
        button.performScrollTo().performClick()
        ui.onNodeWithText("Get 99.0.0-alpha.10").performScrollTo().performClick()
        assertEquals(3, checks)
        assertEquals(Action.Browse("https://github.com/andrepaim/parallax/releases/tag/android-v99.0.0-alpha.10"), actions.single())
    }
}
