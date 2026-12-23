package dev.parallax.app.account

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URL
import java.util.UUID

class ConnectionTest {
    private class MemoryStore : CredentialStore {
        @Volatile var saved: String? = null
        override fun read() = saved
        override fun write(value: String?) { saved = value }
    }

    @Test fun installationIdsKeepTheirUuidAcrossUpgrades() {
        val id = UUID.randomUUID().toString()
        assertEquals("urn:uuid:$id", installationUrn(id))
        assertEquals("urn:uuid:$id", installationUrn("urn:uuid:$id"))
        assertTrue(installationUrn(null).startsWith("urn:uuid:"))
    }

    private fun exercise(run: suspend (ChatGptAccount, MemoryStore) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val pending = MemoryStore()
        val account = ChatGptAccount(scope, MemoryStore(), pending, "https://example.invalid/".toHttpUrl(),
            { error("No model access expected") }, { installationUrn("b309cc94-bee1-4d30-9d76-ac13ee820ca5") },
            MutableStateFlow(true), Dispatchers.Default)
        try {
            withTimeout(8000) {
                account.state.first { it is AccountState.SignedOut }
                run(account, pending)
            }
        } finally {
            account.cancelSignIn()
            scope.cancel()
        }
    }

    @Test fun returningWithoutApprovalCanReopenCancelAndStartFresh() = exercise { account, pending ->
        val first = CompletableDeferred<String>()
        account.signIn { first.complete(it) }
        val listening = AccountState.SigningIn(AccountState.SigningIn.Step.IN_BROWSER)
        account.state.first { it == listening }
        val original = first.await()
        assertEquals(SignInPhase.BROWSER, Account.connectionFor(listening).phase)
        val url = original.toHttpUrl()
        assertEquals("urn:uuid:b309cc94-bee1-4d30-9d76-ac13ee820ca5", url.queryParameter("ext_agent_host_id"))
        assertEquals("Parallax", url.queryParameter("agent_name_hint"))
        var reopened: String? = null
        account.reopenBrowser { reopened = it }
        assertTrue(original == reopened)
        account.cancelSignIn()
        account.state.first { it is AccountState.SignedOut }
        assertNull(pending.saved)
        account.reopenBrowser { fail("Reopened a cancelled attempt") }

        val second = CompletableDeferred<String>()
        account.signIn { second.complete(it) }
        account.state.first { it == listening }
        val next = second.await().toHttpUrl()
        assertNotEquals(url.queryParameter("state"), next.queryParameter("state"))
        assertNotEquals(url.queryParameter("code_challenge"), next.queryParameter("code_challenge"))
        val denial = next.queryParameter("redirect_uri") + "?error=access_denied&state=" + next.queryParameter("state")
        withContext(Dispatchers.IO) { runCatching { URL(denial).readText() } }
        val result = account.state.first { it is AccountState.SignedOut }
        assertEquals(AiProblem.SignInDeclined, (result as AccountState.SignedOut).problem)
        assertNull(pending.saved)
    }

    @Test fun savedAccountCanRefreshModelsAndKeepItsLastListOnNetworkFailure() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val vault = MemoryStore().apply {
            saved = org.json.JSONObject().put("access_token", "token")
                .put("expires_at", System.currentTimeMillis() + 3600000).toString()
        }
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val account = ChatGptAccount(scope, vault, MemoryStore(), "https://example.invalid/".toHttpUrl(),
            {
                when (calls.incrementAndGet()) {
                    1 -> listOf("first", "choice")
                    2 -> throw IOException("Offline")
                    else -> listOf("replacement")
                }
            }, { installationUrn(null) }, MutableStateFlow(true), Dispatchers.Default)
        try {
            withTimeout(5000) {
                account.state.first { it is AccountState.SignedIn }
                account.refreshModels()
                account.state.first { it is AccountState.SignedIn && it.models.size == 2 }
                account.refreshModels()
                val failed = account.state.first { it is AccountState.SignedIn && it.problem == AiProblem.NoNetwork }
                val catalog = Account.connectionFor(failed).catalog
                assertNotNull(catalog.error)
                assertFalse(catalog.refreshing)
                assertEquals("choice", catalog.resolve("choice"))
                account.refreshModels()
                val next = account.state.first { it is AccountState.SignedIn && it.models == listOf("replacement") }
                assertNull(Account.connectionFor(next).catalog.error)
                account.signOut()
                val disconnected = account.state.first { it is AccountState.SignedOut }
                assertTrue(Account.connectionFor(disconnected).catalog.models.isEmpty())
            }
        } finally { scope.cancel() }
    }

    @Test fun expiredSessionCanReconnectEvenWithStoredCredentials() = runBlocking<Unit> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val account = ChatGptAccount(scope, MemoryStore().apply { saved = "{}" }, MemoryStore(),
            "https://example.invalid/".toHttpUrl(), { error("No model access expected") },
            { installationUrn(null) }, MutableStateFlow(true), Dispatchers.Default)
        try {
            withTimeout(8000) {
                account.state.first { it is AccountState.SignedIn }
                account.requireReconnect()
                assertTrue(account.state.value is AccountState.NeedsReconnecting)
                val opened = CompletableDeferred<Unit>()
                account.signIn { opened.complete(Unit) }
                opened.await()
                account.cancelSignIn()
                account.state.first { it is AccountState.NeedsReconnecting }
            }
        } finally {
            account.cancelSignIn()
            scope.cancel()
        }
    }

    @Test fun missingBrowserSurfacesAnActionableFailure() = exercise { account, pending ->
        account.signIn { throw IOException("No browser") }
        val result = account.state.first { it is AccountState.SignedOut && it.problem != null }
        assertTrue(Account.connectionFor(result).message.contains("Enable a web browser"))
        assertNull(pending.saved)
    }
}
