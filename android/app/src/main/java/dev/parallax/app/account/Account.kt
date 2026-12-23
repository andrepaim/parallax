// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import android.app.Activity
import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** One process-wide account; every secret belongs exclusively to this application's sandbox. */
class Account(context: Context) {
    private val engine = shared(context.applicationContext)
    val connected: StateFlow<Boolean> = engine.connected
    val message: StateFlow<String> = engine.message
    fun connect(activity: Activity) = engine.connect(activity)
    fun disconnect() = engine.disconnect()
    suspend fun search(query: String): List<String> = engine.request { token, model, onCall ->
        engine.provider.searchWeb(token, model, query, onCall).links.map { it.url }.distinct()
    }
    suspend fun complete(instructions: String, input: String): String = engine.request { token, model, onCall ->
        engine.provider.respond(token, model, instructions, input, onCall)
    }

    private class Engine(private val app: Context) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val provider = SubscriptionProvider()
        private val starting = AtomicBoolean(false)
        private var setup: Job? = null
        private val requests = RequestGuard()
        private val mutableConnected = MutableStateFlow(false)
        private val mutableMessage = MutableStateFlow("Checking ChatGPT connection…")
        val connected = mutableConnected.asStateFlow()
        val message = mutableMessage.asStateFlow()
        val account = ChatGptAccount(
            scope = scope,
            vault = TokenVault(app),
            pendingVault = TokenVault(app, "parallax-chatgpt-pending", "parallax-pending"),
            authBase = "https://auth.openai.com/".toHttpUrl(),
            modelCatalog = { provider.models(it) },
            installationId = {
                val preferences = app.getSharedPreferences("parallax-installation", Context.MODE_PRIVATE)
                preferences.getString("id", null) ?: UUID.randomUUID().toString().also {
                    check(preferences.edit().putString("id", it).commit()) { "Unable to save installation identity" }
                }
            },
            foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) },
        )
        init {
            scope.launch {
                account.state.collect { state ->
                    mutableConnected.value = state is AccountState.SignedIn && requests.isOpen()
                    mutableMessage.value = when (state) {
                        AccountState.Checking -> "Checking ChatGPT connection…"
                        is AccountState.SigningIn -> when (state.step) {
                            AccountState.SigningIn.Step.STARTING -> "Preparing ChatGPT sign-in…"
                            AccountState.SigningIn.Step.IN_BROWSER -> "Approve Parallax in your browser, then return here."
                            AccountState.SigningIn.Step.RETURN_TO_APP -> "Return to Parallax to finish connecting."
                            AccountState.SigningIn.Step.FINISHING -> "Finishing ChatGPT sign-in…"
                        }
                        is AccountState.SignedIn -> state.problem?.let(::describe) ?: "Connected to ChatGPT"
                        is AccountState.NeedsReconnecting -> state.problem?.let(::describe) ?: "Reconnect your ChatGPT account."
                        is AccountState.SignedOut -> state.problem?.let(::describe) ?: "Sign in through your browser to use your subscription."
                    }
                    if (state !is AccountState.SigningIn && !starting.get()) SignInService.stop(app)
                }
            }
        }
        fun connect(activity: Activity) {
            if (account.state.value is AccountState.SigningIn || !starting.compareAndSet(false, true)) return
            requests.close()
            mutableConnected.value = false
            setup = scope.launch(Dispatchers.Main) {
                try {
                    SignInService.start(activity)
                    val state = account.state.value
                    if (state is AccountState.SignedOut && state.canRetry || state is AccountState.NeedsReconnecting && state.canRetry)
                        account.retrySignIn()
                    else account.signIn(activity.browser())
                    requests.open()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    mutableMessage.value = "Unable to start sign-in. Return to Parallax and try again."
                    SignInService.stop(app)
                } finally { starting.set(false) }
            }
        }
        fun disconnect() {
            requests.close()
            mutableConnected.value = false
            setup?.cancel()
            starting.set(false)
            account.signOut()
            SignInService.stop(app)
        }
        suspend fun <T> request(block: (String, String, (Call) -> Unit) -> T): T = withContext(Dispatchers.IO) {
            val ticket = requests.begin(currentCoroutineContext().job)
            try {
                if (account.state.value !is AccountState.SignedIn) throw ReauthorizationRequired()
                requests.check(ticket)
                ensureActive()
                val result = withCancellableCall { cancelCall ->
                    val onCall: (Call) -> Unit = { call -> requests.onCall(ticket, call); cancelCall(call) }
                    account.session.withAccessToken { token ->
                    requests.check(ticket)
                    val offered = (account.state.value as? AccountState.SignedIn)?.models.orEmpty()
                        .ifEmpty { provider.models(token, onCall) }
                    val model = offered.firstOrNull()
                        ?: throw AccountEntitlementDenied()
                    requests.check(ticket)
                    block(token, model, onCall)
                } }
                requests.check(ticket)
                ensureActive()
                result
            } catch (error: Exception) {
                requests.check(ticket)
                ensureActive()
                mutableMessage.value = describe(aiProblemOf(error))
                if (error is ReauthorizationRequired) mutableConnected.value = false
                throw AiFailure.of(error)
            } finally { requests.end(ticket) }
        }
    }
    companion object {
        @Volatile private var instance: Engine? = null
        private fun shared(context: Context): Engine = instance ?: synchronized(this) {
            instance ?: Engine(context).also { instance = it }
        }
        private fun describe(problem: AiProblem): String = when (problem) {
            AiProblem.SignInDeclined -> "Sign-in ended. Connect again to start a fresh attempt."
            AiProblem.NeedsReconnecting -> "Reconnect your ChatGPT account."
            AiProblem.AllowanceUsedUp -> "ChatGPT usage limit reached. Try again later."
            AiProblem.NoAccess -> "Your ChatGPT subscription does not grant access to this feature."
            AiProblem.ServiceUnavailable -> "ChatGPT is unavailable. Try again later."
            AiProblem.Declined -> "ChatGPT declined this request. Try different wording."
            AiProblem.NoNetwork -> "Could not reach ChatGPT. Check your connection and retry."
            AiProblem.Failed -> "The ChatGPT request failed. Try again."
        }
    }
}
