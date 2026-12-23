// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import androidx.test.platform.app.InstrumentationRegistry
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.net.Socket
import java.net.UnknownHostException
import java.security.KeyStore
import java.util.Date
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignInRecoveryDeviceTest {
    private val signingKey = RSAKeyGenerator(2048).keyID("fixture").generate()

    private fun tokens(nonce: String): String {
        val claims = JWTClaimsSet.Builder().issuer("https://auth.openai.com").audience("issued")
            .subject("test-reader").claim("nonce", nonce).claim("email", "reader@example.invalid")
            .expirationTime(Date(System.currentTimeMillis() + 60_000)).build()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.keyID).build(), claims)
        jwt.sign(RSASSASigner(signingKey))
        return JSONObject().put("id_token", jwt.serialize()).put("access_token", "test-access")
            .put("refresh_token", "test-refresh").put("expires_in", 3600)
            .put("scope", "chatgpt.tokens.use.direct").toString()
    }

    // Play the external browser on the real loopback socket without changing app cleartext policy.
    private fun approve(authorize: HttpUrl) {
        val redirect = requireNotNull(authorize.queryParameter("redirect_uri")).toHttpUrl()
        assertEquals("127.0.0.1", redirect.host)
        val callback = redirect.newBuilder().addQueryParameter("state", authorize.queryParameter("state"))
            .addQueryParameter("code", "test-code").addQueryParameter("client_id", "issued").build()
        Socket("127.0.0.1", redirect.port).use { socket ->
            socket.soTimeout = 5000
            val request = "GET ${callback.encodedPath}?${callback.encodedQuery} HTTP/1.1\r\n" +
                "Host: 127.0.0.1:${redirect.port}\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            assertEquals("HTTP/1.1 200 OK", socket.getInputStream().bufferedReader().readLine())
        }
    }

    @Test fun retryAfterDnsFailureKeepsBrowserApprovalAndSavesVerifiedIdentity() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID()
        val credentials = "test-account-$id"
        val pending = "test-pending-$id"
        val vault = TokenVault(context, credentials, credentials)
        val attempts = TokenVault(context, pending, pending)
        val foreground = MutableStateFlow(false)
        val opened = CompletableDeferred<HttpUrl>()
        val launches = AtomicInteger()
        val exchanges = AtomicInteger()
        val nonce = AtomicReference<String>()
        // The interceptor never calls proceed. No HTTP request can leave this test.
        val http = accountHttpClient().newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.method + " " + request.url.encodedPath) {
                "POST /api/accounts/oauth/token" -> {
                    if (exchanges.incrementAndGet() == 1) throw UnknownHostException("Simulated DNS failure")
                    tokens(nonce.get())
                }
                "GET /.well-known/jwks.json" -> JWKSet(signingKey.toPublicJWK()).toString()
                else -> error("Unexpected sign-in request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(body.toResponseBody()).build()
        }.build()
        val job = SupervisorJob()
        val account = ChatGptAccount(
            scope = CoroutineScope(job + Dispatchers.IO), vault = vault, pendingVault = attempts,
            authBase = "https://auth.invalid/".toHttpUrl(), installationId = { "urn:uuid:$id" },
            modelCatalog = { check(it == "test-access"); listOf("test-model") },
            foreground = foreground, http = http
        )
        try {
            withTimeout(20_000) {
                account.state.first { it is AccountState.SignedOut }
                account.signIn { url ->
                    launches.incrementAndGet()
                    opened.complete(url.toHttpUrl())
                }
                val authorize = opened.await()
                nonce.set(requireNotNull(authorize.queryParameter("nonce")))
                approve(authorize)
                account.state.first { it == AccountState.SigningIn(AccountState.SigningIn.Step.RETURN_TO_APP) }
                assertEquals(0, exchanges.get())
                foreground.value = true
                val failed = account.state.first { it is AccountState.SignedOut }
                assertEquals(SignInPhase.RETRY, Account.connectionFor(failed).phase)
                assertTrue("The account must remain empty until verified", vault.read() == null)
                assertNotNull(attempts.read())

                account.retrySignIn()
                val connected = account.state.first { it is AccountState.SignedIn && it.models.isNotEmpty() }
                assertEquals(AccountState.SignedIn(listOf("test-model")), connected)
                assertEquals(1, launches.get())
                assertEquals(2, exchanges.get())
                assertEquals("reader@example.invalid", account.displayEmail())
                val saved = JSONObject(requireNotNull(TokenVault(context, credentials, credentials).read()))
                assertEquals("test-reader", saved.getString("subject"))
                assertEquals("issued", saved.getString("client_id"))
                assertTrue("The pending approval must be cleared", attempts.read() == null)
            }
        } finally {
            account.cancelSignIn()
            job.cancelAndJoin()
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            for (name in listOf(credentials, pending)) {
                context.deleteSharedPreferences(name)
                keys.deleteEntry(name)
            }
        }
    }
}
