package dev.parallax.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.parallax.app.account.Account
import dev.parallax.app.account.AccountState
import dev.parallax.app.account.signInProblem
import dev.parallax.app.account.SignInPhase
import dev.parallax.app.ui.Parallax
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ConnectionDeviceTest {
    @get:Rule val ui = createComposeRule()

    @Test fun pendingConnectionStaysVisibleAndCanBeResumedOrCancelled() {
        val actions = mutableListOf<Action>()
        val screen = mutableStateOf(State())
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithContentDescription("Account").performClick()
        ui.onNodeWithText("Connect ChatGPT").performScrollTo().performClick()
        ui.runOnIdle { screen.value = State(signInPhase = SignInPhase.STARTING, accountMessage = "Preparing…") }
        ui.onNodeWithText("Preparing…").assertIsDisplayed()
        ui.onNodeWithText("Connect ChatGPT").assertDoesNotExist()
        ui.runOnIdle { screen.value = State(signInPhase = SignInPhase.BROWSER, accountMessage = "Waiting…") }
        ui.onNodeWithText("Waiting…").assertIsDisplayed()
        ui.onNodeWithText("Reopen browser").performClick()
        ui.onNodeWithText("Cancel sign-in").performClick()
        ui.runOnIdle { screen.value = State(accountMessage = "Sign-in ended.") }
        ui.onNodeWithText("Sign-in ended.").assertIsDisplayed()
        ui.onNodeWithText("Connect ChatGPT").performScrollTo().performClick()
        ui.runOnIdle { screen.value = State(connected = true, accountMessage = "Connected to ChatGPT") }
        ui.onNodeWithText("Connected to ChatGPT").assertIsDisplayed()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithContentDescription("Account").assertIsDisplayed().assert(hasStateDescription("Connected"))
        assertEquals(listOf(Action.Connect, Action.Connect, Action.CancelSignIn, Action.Connect), actions)
    }

    @Test fun accountOffersOnlySafeActionsAfterBrowserApproval() {
        val actions = mutableListOf<Action>()
        fun failure(retry: Boolean): State {
            val problem = signInProblem(java.net.SocketException("private"), finishing = true, retry = retry, verifying = false)
            val result = Account.connectionFor(AccountState.SignedOut(problem, retry))
            return State(signInPhase = result.phase, accountMessage = result.message)
        }
        val screen = mutableStateOf(failure(true))
        ui.setContent { Parallax(screen.value) { actions.add(it) } }
        ui.onNodeWithContentDescription("Account").performClick()
        ui.onNodeWithText("Browser approval received", substring = true).assertExists()
        ui.onNodeWithText("Retry connection").performScrollTo().performClick()
        ui.onNodeWithText("Cancel sign-in").performScrollTo().performClick()
        ui.runOnIdle { screen.value = failure(false) }
        ui.onNodeWithText("new approval", substring = true).assertExists()
        ui.onNodeWithText("Retry connection").assertDoesNotExist()
        ui.onNodeWithText("Connect ChatGPT").performScrollTo().performClick()
        assertEquals(listOf(Action.Connect, Action.CancelSignIn, Action.Connect), actions)
    }
}
