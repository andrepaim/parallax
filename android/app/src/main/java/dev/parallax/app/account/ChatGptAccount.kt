// SPDX-License-Identifier: GPL-3.0-only
// Adapted for Parallax; source provenance is in ATTRIBUTION.md in this directory.
package dev.parallax.app.account

import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

/** Owns authorization independently of Activity instances. Pending PKCE state stays encrypted. */
class ChatGptAccount internal constructor(
    private val scope: CoroutineScope,
    private val vault: CredentialStore, private val pendingVault: CredentialStore,
    authBase: HttpUrl, private val modelCatalog: (String) -> List<String>,
    private val installationId: () -> String,
    private val foreground: Flow<Boolean>,
    /** Where the browser is opened from: the main thread in the app. */
    private val main: CoroutineContext = Dispatchers.Main,
    http: OkHttpClient = accountHttpClient(),
) : AccountController {
    private val mutable = MutableStateFlow<AccountState>(AccountState.Checking)
    override val state: StateFlow<AccountState> = mutable.asStateFlow()

    /** Set when a connection that existed can no longer be used, until a sign-in succeeds or the person signs out. */
    @Volatile private var lost = false
    @Volatile private var signingOut = false
    @Volatile private var models: List<String> = emptyList()

    /** Shared with the gateway, so that refreshes are serialized and a revoked connection shows here. */
    val session = AuthSession(vault::read, vault::write, authBase, http, onCredentialsChanged = { connected ->
        if (!connected && !signingOut) {
            lost = true; models = emptyList()
            mutable.value = AccountState.NeedsReconnecting()
        }
    })
    private var operation: Job? = null
    private var server: LoopbackCallbackServer? = null
    @Volatile private var browserUrl: String? = null
    private var pendingAttempt: OAuthAttempt? = null
    private var pendingCallback: String? = null
    private var pendingCreatedAt = 0L
    private val generation = AtomicLong()

    /**
     * Serializes the pending vault's writes, and the attempt's own changes of state, with Cancel:
     * an attempt whose [generation] is over (Cancel, sign-out or a new attempt) changes nothing.
     */
    private val pendingLock = Any()

    init {
        operation = scope.launch(Dispatchers.IO) {
            val stored = runCatching { vault.read() != null }
            lost = stored.isFailure
            if (mutable.value == AccountState.Checking) mutable.value = when {
                stored.isFailure -> AccountState.NeedsReconnecting()
                stored.getOrThrow() -> AccountState.SignedIn()
                else -> AccountState.SignedOut()
            }
            restorePending()
        }
    }

    private val signingIn get() = mutable.value is AccountState.SigningIn
    private fun step(step: AccountState.SigningIn.Step) { mutable.value = AccountState.SigningIn(step) }

    /** Runs [change] only while [epoch] is still the attempt under way; otherwise the job stops here. */
    private fun <T> current(epoch: Long, change: () -> T): T = synchronized(pendingLock) {
        if (generation.get() != epoch) throw CancellationException("Sign-in attempt is over")
        change()
    }

    /** Where the account rests after a sign-in ended: decided by what the vault holds now. Call off the main thread. */
    private fun resting(problem: AiProblem?, canRetry: Boolean = false): AccountState {
        val stored = runCatching { vault.read() != null }
        return when {
            !lost && stored.getOrNull() == true -> AccountState.SignedIn(models, problem)
            stored.isFailure || lost -> AccountState.NeedsReconnecting(problem, canRetry)
            else -> AccountState.SignedOut(problem, canRetry)
        }
    }

    private fun authorizationUrl(attempt: OAuthAttempt): String {
        return AUTHORIZE.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", attempt.clientId ?: "dynamic_agent_client")
            .apply { if (attempt.clientId == null) addQueryParameter("agent_name_hint", "Parallax") }
            .addQueryParameter("ext_agent_host_id", installationId()).addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", attempt.redirectUri)
            .addQueryParameter("scope", "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct")
            .addQueryParameter("resource", "https://api.openai.com/v1").addQueryParameter("state", attempt.state)
            .addQueryParameter("nonce", attempt.nonce).addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", pkceChallenge(attempt.verifier)).build().toString()
    }

    /** Reuse the existing state, PKCE challenge and listening socket until the callback arrives. */
    fun reopenBrowser(browser: Browser) {
        val url = browserUrl ?: return
        if (mutable.value == AccountState.SigningIn(AccountState.SigningIn.Step.IN_BROWSER)) browser.open(url)
    }

    override fun signIn(browser: Browser) {
        if (signingIn) return
        val epoch = generation.incrementAndGet()
        operation?.cancel(); server?.close()
        step(AccountState.SigningIn.Step.STARTING)
        operation = scope.launch(Dispatchers.IO) {
            var owned: LoopbackCallbackServer? = null
            try {
                session.clearPendingConnection()
                pendingCreatedAt = System.currentTimeMillis()
                val listener = LoopbackCallbackServer(); owned = listener; server = listener
                // An unreadable vault (e.g. an invalidated Keystore key) counts as empty: sign in afresh and replace it.
                val saved = runCatching { vault.read()?.let(::JSONObject) }.getOrNull()
                val clientId = saved?.optString("client_id")?.takeIf { it.isNotBlank() && it != "dynamic_agent_client" }
                val attempt = OAuthAttempt(random(), random(), random(), listener.redirectUri, clientId)
                pendingAttempt = attempt; pendingCallback = null; savePending(attempt, null, epoch)
                val url = authorizationUrl(attempt)
                try {
                    withContext(main) { browser.open(url) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    throw NoBrowser(error)
                }
                current(epoch) { browserUrl = url; step(AccountState.SigningIn.Step.IN_BROWSER) }
                // The listener answers browser repeats of this callback until finish() ends or the attempt is cancelled.
                val callback = listener.awaitCallback(attempt)
                current(epoch) { browserUrl = null; pendingCallback = callback; savePending(attempt, callback, epoch) }
                finish(attempt, callback, epoch)
            } catch (error: Exception) { if (currentCoroutineContext().isActive) fail(error) }
            finally { owned?.close(); if (server === owned) server = null }
        }
    }

    /** Clears the attempt under way, if any, without deciding the state. */
    private fun stopAttempt(): Long {
        val epoch = generation.incrementAndGet()
        browserUrl = null
        server?.close(); operation?.cancel()
        pendingAttempt = null; pendingCallback = null
        return epoch
    }

    override fun cancelSignIn() {
        val wasSigningIn = signingIn || canRetry()
        val attempt = pendingAttempt
        val epoch = stopAttempt()
        scope.launch(Dispatchers.IO) {
            if (generation.get() != epoch) return@launch
            // Waits for an exchange under way (the session's lock). Tokens it wrote just as Cancel
            // was pressed are taken back: Cancel wins until the account has taken the connection up.
            attempt?.let(session::withdraw)
            // After any write of the attempt under way: one that comes later sees the attempt is over.
            synchronized(pendingLock) { pendingVault.write(null) }
            session.clearPendingConnection()
            if (!wasSigningIn) return@launch
            val s = resting(AiProblem.SignInDeclined)
            // Cancel came after the sign-in had finished: it stays, with nothing declined.
            mutable.value = if (s is AccountState.SignedIn) s.copy(problem = null) else s
        }
    }

    private fun canRetry() = when (val s = mutable.value) {
        is AccountState.SignedOut -> s.canRetry
        is AccountState.NeedsReconnecting -> s.canRetry
        else -> false
    }

    override fun retrySignIn() {
        if (!canRetry()) return
        val epoch = generation.get()
        step(AccountState.SigningIn.Step.FINISHING)
        operation = scope.launch(Dispatchers.IO) {
            val attempt = pendingAttempt
            if (attempt == null || !session.canRetryConnection() ||
                System.currentTimeMillis() - pendingCreatedAt !in 0L..600_000L) {
                current(epoch) {
                    session.clearPendingConnection()
                    runCatching { pendingVault.write(null) }
                    pendingAttempt = null
                    pendingCallback = null
                    mutable.value = resting(AiProblem.SignInDeclined)
                }
                return@launch
            }
            try {
                val job = currentCoroutineContext().job
                // Only AuthSession knows whether delivery was safe. Never fall back to reposting the callback.
                session.retryConnection { job.isActive }
                currentCoroutineContext().ensureActive()
                connected(attempt)
            } catch (error: Exception) { if (currentCoroutineContext().isActive) fail(error) }
        }
    }

    override fun signOut() {
        val epoch = stopAttempt()
        scope.launch(Dispatchers.IO) {
            signingOut = true
            try {
                runCatching { pendingVault.write(null) }
                session.disconnect()
                lost = false; models = emptyList()
                if (generation.get() == epoch) mutable.value = AccountState.SignedOut()
            } finally { signingOut = false }
        }
    }

    /** A rejected refresh can leave the previous credentials in storage. Keep them for identity checks. */
    internal fun requireReconnect() {
        if (mutable.value is AccountState.SignedIn) {
            lost = true
            models = emptyList()
            mutable.update { if (it is AccountState.SignedIn) AccountState.NeedsReconnecting() else it }
        }
    }

    override fun refreshModels() {
        val epoch = generation.get()
        val previous = mutable.value as? AccountState.SignedIn ?: return
        val loading = previous.copy(refreshing = true, problem = null)
        if (previous.refreshing || !mutable.compareAndSet(previous, loading)) return
        scope.launch(Dispatchers.IO) {
            try {
                val offered = session.withAccessToken(modelCatalog)
                current(epoch) {
                    if (mutable.compareAndSet(loading, AccountState.SignedIn(offered))) models = offered
                }
            } catch (error: Exception) {
                if (generation.get() != epoch) return@launch
                if (error is ReauthorizationRequired) requireReconnect()
                else mutable.compareAndSet(loading, previous.copy(problem = aiProblemOf(error)))
            }
        }
    }

    override suspend fun displayEmail(): String? = withContext(Dispatchers.IO) {
        if (state.value !is AccountState.SignedIn) return@withContext null
        // The identity token was verified before being saved in the encrypted vault.
        runCatching {
            val saved = JSONObject(vault.read() ?: return@withContext null)
            val claims = com.nimbusds.jwt.SignedJWT.parse(saved.getString("id_token")).jwtClaimsSet
            claims.getStringClaim("email")?.takeIf { claims.subject == saved.getString("subject") && it.isNotBlank() }
        }.getOrNull()
    }

    private suspend fun finish(attempt: OAuthAttempt, callback: String, epoch: Long) {
        current(epoch) { step(AccountState.SigningIn.Step.RETURN_TO_APP) }
        foreground.first { it }
        val job = currentCoroutineContext().job
        current(epoch) { step(AccountState.SigningIn.Step.FINISHING) }
        markExchanging(epoch)
        session.exchange(attempt, callback) { job.isActive }
        currentCoroutineContext().ensureActive()
        connected(attempt)
    }

    private fun connected(attempt: OAuthAttempt) {
        // Cancel took the tokens back first: nothing to connect.
        if (!session.settle(attempt)) return
        // A failure to remove an already marked "exchanging" entry must not hide a verified account.
        runCatching { pendingVault.write(null) }
        pendingAttempt = null; pendingCallback = null
        lost = false; models = emptyList()
        mutable.value = AccountState.SignedIn()
        refreshModels()
    }

    private fun fail(error: Exception) {
        if (error is CancellationException || error is java.net.SocketException && operation?.isCancelled == true) return
        browserUrl = null
        val retry = session.canRetryConnection()
        if (!retry) { runCatching { pendingVault.write(null) }; pendingAttempt = null; pendingCallback = null }
        val finishing = mutable.value == AccountState.SigningIn(AccountState.SigningIn.Step.FINISHING)
        val problem = if (error is NoBrowser) AiProblem.NoBrowser
            else signInProblem(error, finishing, retry, session.awaitingVerification())
        mutable.value = resting(problem, canRetry = retry)
    }

    private suspend fun restorePending() {
        val epoch = generation.get()
        var owned: LoopbackCallbackServer? = null
        try {
            // Pending PKCE state is short-lived; an unreadable copy is discarded rather than reported as a failed sign-in.
            val json = runCatching { pendingVault.read()?.let(::JSONObject) }.getOrElse { pendingVault.write(null); null } ?: return
            currentCoroutineContext().ensureActive()
            if (System.currentTimeMillis() - json.getLong("createdAt") > 600_000) { pendingVault.write(null); return }
            if (json.optString("phase") == "exchanging") {
                pendingVault.write(null)
                // The app stopped during the exchange: the code may be used, so only a fresh sign-in helps.
                mutable.value = resting(AiProblem.SignInDeclined)
                return
            }
            val attempt = OAuthAttempt(json.getString("state"), json.getString("nonce"), json.getString("verifier"), json.getString("redirectUri"), json.optString("clientId").takeIf(String::isNotBlank))
            pendingAttempt = attempt; pendingCreatedAt = json.getLong("createdAt")
            pendingCallback = json.optString("callback").takeIf(String::isNotBlank)
            if (pendingCallback != null) finish(attempt, pendingCallback!!, epoch) else {
                val remaining = (600_000 - (System.currentTimeMillis() - pendingCreatedAt)).coerceAtLeast(1)
                val listener = LoopbackCallbackServer(timeoutMs = remaining, port = URI(attempt.redirectUri).port); owned = listener; server = listener
                check(listener.redirectUri == attempt.redirectUri)
                val url = authorizationUrl(attempt)
                current(epoch) { browserUrl = url; step(AccountState.SigningIn.Step.IN_BROWSER) }
                val callback = listener.awaitCallback(attempt)
                current(epoch) { browserUrl = null; pendingCallback = callback; savePending(attempt, callback, epoch) }
                finish(attempt, callback, epoch)
            }
        } catch (error: Exception) { if (currentCoroutineContext().isActive) fail(error) }
        finally { owned?.close(); if (server === owned) server = null }
    }

    /** Keeps [attempt] (and its [callback]) in the pending vault, while [epoch] is still the attempt under way. */
    private fun updatePending(epoch: Long, write: () -> Unit) = current(epoch) {
        try {
            write()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            throw SignInStorageFailure(error)
        }
    }

    private fun savePending(attempt: OAuthAttempt, callback: String?, epoch: Long) = updatePending(epoch) {
        pendingVault.write(JSONObject().put("state", attempt.state).put("nonce", attempt.nonce).put("verifier", attempt.verifier)
            .put("redirectUri", attempt.redirectUri).put("clientId", attempt.clientId ?: "").put("callback", callback ?: "").put("createdAt", pendingCreatedAt).put("phase", if (callback == null) "listening" else "received").toString())
    }
    private fun markExchanging(epoch: Long) = updatePending(epoch) {
        val saved = checkNotNull(pendingVault.read())
        pendingVault.write(JSONObject(saved).put("phase", "exchanging").toString())
    }
    private fun random(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    /** The browser could not be opened (no app on the phone opens web pages). */
    private class NoBrowser(cause: Exception) : IllegalStateException("No browser could open the sign-in page", cause)

    companion object {
        /** OpenAI's authorization page (docs/phase0-desk-checks.md section 2). */
        const val AUTHORIZE = "https://auth.openai.com/api/accounts/authorize"

    }
}
