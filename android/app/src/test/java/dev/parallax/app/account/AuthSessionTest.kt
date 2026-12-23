// SPDX-License-Identifier: GPL-3.0-only
// Adapted for Parallax; source provenance is in ATTRIBUTION.md in this directory.
// Copied from DistillPod's app/src/test/java/dev/distillpod/android/AuthSessionTest.kt at commit
// 8b204f715d3d175b49089420c0f31e17b79effee (GPL-3.0-only). Changes: the package; plain JUnit instead of Robolectric.
package dev.parallax.app.account
import com.nimbusds.jose.*
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.*
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Date

class AuthSessionTest {
    @Test fun `token exchange verifies identity before saving credentials`() {
        val key = RSAKeyGenerator(2048).keyID("key").generate()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("key").build(), JWTClaimsSet.Builder()
            .issuer("https://auth.openai.com").subject("account").audience("issued").claim("nonce", "nonce").expirationTime(Date(System.currentTimeMillis() + 60000)).build())
        jwt.sign(RSASSASigner(key))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONObject().put("access_token", "access").put("refresh_token", "refresh").put("id_token", jwt.serialize())
                .put("expires_in", 3600).put("scope", "chatgpt.tokens.use.direct").toString()))
            server.enqueue(MockResponse().setBody(JWKSet(key.toPublicJWK()).toString()))
            var saved: String? = null
            val auth = AuthSession({ saved }, { saved = it }, server.url("/"))
            val p = OAuthAttempt("state", "nonce", "verifier", "http://127.0.0.1:1455/auth/callback")
            auth.exchange(p, "http://127.0.0.1:1455/auth/callback?state=state&code=code&client_id=issued")
            assertEquals("access", auth.accessToken())
            assertEquals("account", JSONObject(saved!!).getString("subject"))
            val request = server.takeRequest()
            assertTrue(request.body.readUtf8().contains("code_verifier=verifier"))
        }
    }
    @Test fun `signing in without plan permission never saves a usable session`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"access_token":"access","scope":"openid"}"""))
            var saved: String? = null
            val auth = AuthSession({ saved }, { saved = it }, server.url("/"))
            val p = OAuthAttempt("s", "n", "v", "http://127.0.0.1:1455/auth/callback")
            assertThrows(IllegalArgumentException::class.java) { auth.exchange(p, "http://127.0.0.1:1455/auth/callback?state=s&code=c&client_id=i") }
            assertNull(saved)
        }
    }
    @Test fun `reconnecting replaces a credential vault that can no longer be decrypted`() {
        val key = RSAKeyGenerator(2048).keyID("key").generate()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("key").build(), JWTClaimsSet.Builder()
            .issuer("https://auth.openai.com").subject("account").audience("issued").claim("nonce", "nonce").expirationTime(Date(System.currentTimeMillis() + 60000)).build())
        jwt.sign(RSASSASigner(key))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(JSONObject().put("access_token", "access").put("refresh_token", "refresh").put("id_token", jwt.serialize())
                .put("expires_in", 3600).put("scope", "chatgpt.tokens.use.direct").toString()))
            server.enqueue(MockResponse().setBody(JWKSet(key.toPublicJWK()).toString()))
            var saved: String? = "unreadable"
            val auth = AuthSession({ saved?.takeUnless { it == "unreadable" } ?: if (saved == null) null else throw javax.crypto.AEADBadTagException("invalidated key") }, { saved = it }, server.url("/"))
            val p = OAuthAttempt("state", "nonce", "verifier", "http://127.0.0.1:1455/auth/callback", clientId = "issued")
            auth.exchange(p, "http://127.0.0.1:1455/auth/callback?state=state&code=code&client_id=issued")
            assertEquals("account", JSONObject(saved!!).getString("subject"))
            assertEquals("access", auth.accessToken())
        }
    }
    @Test fun `an unreadable credential vault asks for reconnection instead of failing opaquely`() {
        var changed: Boolean? = null
        val auth = AuthSession({ throw javax.crypto.AEADBadTagException("invalidated key") }, { error("No write expected") }, onCredentialsChanged = { changed = it })
        assertThrows(ReauthorizationRequired::class.java) { auth.accessToken() }
        assertThrows(ReauthorizationRequired::class.java) { auth.withAccessToken { it } }
        assertNull(changed)
    }

    @Test fun verificationOutageRetriesOnlyTheKeysAndPreservesTheOriginalExpiry() {
        val key = RSAKeyGenerator(2048).keyID("fixture").generate()
        val identity = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("fixture").build(),
            JWTClaimsSet.Builder().issuer("https://auth.openai.com").subject("reader").audience("issued")
                .claim("nonce", "nonce").expirationTime(Date(System.currentTimeMillis() + 60_000)).build())
        identity.sign(RSASSASigner(key))
        MockWebServer().use { server ->
            val tokens = JSONObject().put("access_token", "access").put("refresh_token", "refresh")
                .put("id_token", identity.serialize()).put("scope", "chatgpt.tokens.use.direct").put("expires_in", 3600)
            server.enqueue(MockResponse().setBody(tokens.toString()))
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody(JWKSet(key.toPublicJWK()).toString()))
            var saved: String? = null
            var now = 1000L
            val session = AuthSession({ saved }, { saved = it }, server.url("/"), clock = { now })
            val attempt = OAuthAttempt("state", "nonce", "verifier", "http://127.0.0.1:1455/auth/callback")
            val error = assertThrows(AccountServerError::class.java) {
                session.exchange(attempt, attempt.redirectUri + "?state=state&code=test&client_id=issued")
            }
            assertTrue(session.awaitingVerification())
            assertNull(saved)
            val problem = signInProblem(error, finishing = true, retry = true, verifying = true)
            val ui = Account.connectionFor(AccountState.SignedOut(problem, canRetry = true))
            assertEquals(SignInPhase.RETRY, ui.phase)
            assertTrue(ui.message.contains("verification is pending"))
            now += 5000
            session.retryConnection()
            assertFalse(session.canRetryConnection())
            assertEquals(3601000L, JSONObject(saved!!).getLong("expires_at"))
            assertEquals("access", session.accessToken())
            assertEquals(3, server.requestCount)
            assertEquals(listOf("POST", "GET", "GET"), List(3) { server.takeRequest().method })
        }
    }
}
