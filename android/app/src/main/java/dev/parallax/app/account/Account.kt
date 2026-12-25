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

enum class SignInPhase { READY, STARTING, BROWSER, FINISHING, RETRY }
data class ModelCatalog(
    val models: List<String> = emptyList(),
    val refreshing: Boolean = false,
    val error: String? = null
) {
    fun resolve(preferred: String): String? = models.firstOrNull { it == preferred } ?: models.firstOrNull()
}

data class Connection(
    val message: String,
    val phase: SignInPhase = SignInPhase.READY,
    val connected: Boolean = false,
    val catalog: ModelCatalog = ModelCatalog()
)

// Alpha 1 saved a bare UUID. Keep its identity and send the same URN form as DistillPod.
internal fun installationUrn(saved: String?): String {
    val id = saved?.removePrefix("urn:uuid:")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    return "urn:uuid:${id ?: UUID.randomUUID()}"
}

/** One process-wide account; every secret belongs exclusively to this application's sandbox. */
class Account(context: Context, private val preferredModel: () -> String) {
    private val engine = shared(context.applicationContext)
    val connection = engine.status.asStateFlow()
    internal val generation get() = engine.generation
    internal suspend fun topicSearch(prompt: String, expected: Long): WebAnswer =
        engine.request(preferredModel()) { token, model, onCall ->
            if (expected != generation) throw CancellationException("Account changed")
            engine.provider.searchWeb(token, model, prompt, onCall, allowCitationOverflow = true)
        }
    internal suspend fun groupReports(input: String, expected: Long): String =
        engine.request(preferredModel()) { token, model, onCall ->
            if (expected != generation) throw CancellationException("Account changed")
            engine.provider.respond(token, model, dev.parallax.app.discovery.topic.GROUP_PROMPT, input, onCall)
        }
    fun refreshModels() = engine.account.refreshModels()
    fun cancelSignIn() = engine.cancelSignIn()
    fun connect(activity: Activity) = engine.connect(activity)
    fun disconnect() = engine.disconnect()
    suspend fun search(query: String): List<String> = research(query).links.map { it.url }.distinct()
    suspend fun research(query: String): WebAnswer = research(query, allowCitationOverflow = false)
    internal suspend fun research(query: String, allowCitationOverflow: Boolean): WebAnswer =
        engine.request(preferredModel()) { token, model, onCall ->
            engine.provider.searchWeb(token, model, query, onCall, allowCitationOverflow)
        }
    suspend fun complete(instructions: String, input: String): String = engine.request(preferredModel()) { token, model, onCall ->
        engine.provider.respond(token, model, instructions, input, onCall)
    }

    private class Engine(private val app: Context) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val provider = SubscriptionProvider()
        private val starting = AtomicBoolean(false)
        private var setup: Job? = null
        private val requests = RequestGuard()
        val generation get() = requests.generation()
        val status = MutableStateFlow(Connection("Checking ChatGPT connection…", SignInPhase.STARTING))
        val account = ChatGptAccount(
            scope = scope,
            vault = TokenVault(app),
            pendingVault = TokenVault(app, "parallax-chatgpt-pending", "parallax-pending"),
            authBase = "https://auth.openai.com/".toHttpUrl(),
            modelCatalog = { provider.models(it) },
            installationId = {
                val preferences = app.getSharedPreferences("parallax-installation", Context.MODE_PRIVATE)
                val saved = preferences.getString("id", null)
                val id = installationUrn(saved)
                if (id != saved) check(preferences.edit().putString("id", id).commit())
                id
            },
            foreground = ProcessLifecycleOwner.get().lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) },
        )
        init {
            scope.launch {
                account.state.collect { state ->
                    status.value = connectionFor(state)
                    if (state !is AccountState.SigningIn && !starting.get()) SignInService.stop(app)
                }
            }
        }
        fun connect(activity: Activity) {
            val current = account.state.value
            if (current is AccountState.Checking || current is AccountState.SignedIn) return
            if (current is AccountState.SigningIn && current.step != AccountState.SigningIn.Step.IN_BROWSER) return
            if (!starting.compareAndSet(false, true)) return
            status.value = Connection("Preparing ChatGPT sign-in…", SignInPhase.STARTING)
            setup = scope.launch(Dispatchers.Main) {
                try {
                    SignInService.start(activity)
                    val state = account.state.value
                    when {
                        state is AccountState.SigningIn -> {
                            account.reopenBrowser(activity.browser())
                            status.value = connectionFor(account.state.value)
                        }
                        state is AccountState.SignedIn || state == AccountState.Checking ->
                            status.value = connectionFor(state)
                        else -> {
                            requests.close()
                            requests.open()
                            if (state is AccountState.SignedOut && state.canRetry ||
                                state is AccountState.NeedsReconnecting && state.canRetry) account.retrySignIn()
                            else account.signIn(activity.browser())
                        }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException && error !is TimeoutCancellationException) throw error
                    val pending = account.state.value is AccountState.SigningIn
                    status.value = Connection(
                        if (error is android.content.ActivityNotFoundException) describe(AiProblem.NoBrowser)
                        else "Unable to start sign-in. Try again or check your default browser.",
                        if (pending) SignInPhase.BROWSER else SignInPhase.READY
                    )
                    if (!pending) SignInService.stop(app)
                } finally {
                    starting.set(false)
                    if (account.state.value !is AccountState.SigningIn) SignInService.stop(app)
                }
            }
        }
        fun cancelSignIn() {
            if (account.state.value is AccountState.SignedIn) return
            setup?.cancel()
            account.cancelSignIn()
            SignInService.stop(app)
        }
        fun disconnect() {
            requests.close()
            setup?.cancel()
            account.signOut()
            SignInService.stop(app)
        }
        suspend fun <T> request(preferred: String, block: (String, String, (Call) -> Unit) -> T): T = withContext(Dispatchers.IO) {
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
                        val model = ModelCatalog(offered).resolve(preferred) ?: throw AccountEntitlementDenied()
                        requests.check(ticket)
                        block(token, model, onCall)
                    }
                }
                requests.check(ticket)
                ensureActive()
                result
            } catch (error: Exception) {
                requests.check(ticket)
                ensureActive()
                if (error is ReauthorizationRequired) account.requireReconnect()
                status.update { it.copy(message = describe(aiProblemOf(error)),
                    connected = it.connected && error !is ReauthorizationRequired) }
                throw AiFailure.of(error)
            } finally { requests.end(ticket) }
        }
    }
    companion object {
        @Volatile private var instance: Engine? = null
        private fun shared(context: Context): Engine = instance ?: synchronized(this) {
            instance ?: Engine(context).also { instance = it }
        }
        internal fun connectionFor(state: AccountState): Connection = when (state) {
            AccountState.Checking -> Connection("Checking ChatGPT connection…", SignInPhase.STARTING)
            is AccountState.SigningIn -> when (state.step) {
                AccountState.SigningIn.Step.STARTING -> Connection("Opening your browser…", SignInPhase.STARTING)
                AccountState.SigningIn.Step.IN_BROWSER -> Connection(
                    "Waiting for approval. Finish signing in through your browser, then return to Parallax.",
                    SignInPhase.BROWSER)
                AccountState.SigningIn.Step.RETURN_TO_APP, AccountState.SigningIn.Step.FINISHING ->
                    Connection("Finishing ChatGPT sign-in…", SignInPhase.FINISHING)
            }
            is AccountState.SignedIn -> Connection(
                state.problem?.let(::describe) ?: "Connected to ChatGPT", connected = true,
                catalog = ModelCatalog(state.models, state.refreshing, state.problem?.let(::describe))
            )
            is AccountState.NeedsReconnecting -> Connection(state.problem?.let(::describe) ?: "Reconnect your ChatGPT account.",
                if (state.canRetry) SignInPhase.RETRY else SignInPhase.READY)
            is AccountState.SignedOut -> Connection(state.problem?.let(::describe) ?: "Sign in through your browser to use your subscription.",
                if (state.canRetry) SignInPhase.RETRY else SignInPhase.READY)
        }

        private fun describe(problem: AiProblem): String = when (problem) {
            AiProblem.BrowserReturnFailed -> "Parallax couldn’t receive the browser response on this device. Start sign-in again."
            AiProblem.SignInStorage -> "Android couldn’t save sign-in securely. Unlock your device, check free space and reconnect."
            is AiProblem.SignInConnection -> {
                val reason = when (problem.cause) {
                    AiProblem.SignInConnection.Cause.DNS -> "This network couldn’t find the sign-in server."
                    AiProblem.SignInConnection.Cause.TLS -> "The secure connection failed. Check the device clock and network."
                    AiProblem.SignInConnection.Cause.TIMEOUT -> "The sign-in connection timed out."
                    AiProblem.SignInConnection.Cause.UNREACHABLE -> "The sign-in server couldn’t be reached."
                    AiProblem.SignInConnection.Cause.SERVICE -> "The verification service is temporarily unavailable."
                    AiProblem.SignInConnection.Cause.INTERRUPTED -> "The sign-in connection was interrupted."
                }
                when (problem.step) {
                    AiProblem.SignInConnection.Step.BEFORE_SEND ->
                        "Browser approval received. $reason Try another network and tap Retry connection."
                    AiProblem.SignInConnection.Step.VERIFICATION ->
                        "Account verification is pending. $reason Tap Retry connection to finish without reopening the browser."
                    AiProblem.SignInConnection.Step.RESPONSE_LOST ->
                        "Browser approval received. $reason Parallax couldn’t confirm the exchange. Tap Connect ChatGPT for a new approval."
                }
            }
            AiProblem.NoBrowser -> "No browser could open the sign-in page. Enable a web browser and try again."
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
