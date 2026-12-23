package dev.parallax.app.account

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.Proxy

class AuthTransportTest {
    private val listening = InetAddress.getByName("127.0.0.1")
    private val refused = InetAddress.getByName("127.0.0.2")
    private val attempt = OAuthAttempt("state", "nonce", "verifier", "http://127.0.0.1:1455/auth/callback")
    private val callback = "${attempt.redirectUri}?state=state&code=approval&client_id=issued"

    private fun MockWebServer.session(addresses: () -> List<InetAddress>): AuthSession {
        start(listening, 0)
        val client = accountHttpClient().newBuilder().proxy(Proxy.NO_PROXY).dns(object : Dns {
            override fun lookup(hostname: String) = addresses()
        }).build()
        return AuthSession({ null }, { error("Unexpected credential write") },
            "http://auth.test:$port/".toHttpUrl(), http = client)
    }

    // A terminal reply makes delivery observable without identity verification or real tokens.
    private fun rejectedCode() = MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}""")

    private fun MockWebServer.assertOneExchange() {
        assertEquals(1, requestCount)
        val request = takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/accounts/oauth/token", request.path)
        assertTrue(request.body.readUtf8().split('&').contains("code=approval"))
    }

    @Test fun unreachableFirstAddressFallsBackBeforeSendingTheCode() {
        MockWebServer().use { server ->
            val session = server.session { listOf(refused, listening) }
            server.enqueue(rejectedCode())
            assertThrows(AuthorizationCodeRejected::class.java) { session.exchange(attempt, callback) }
            server.assertOneExchange()
            assertFalse(session.canRetryConnection())
        }
    }

    @Test fun refusedConnectionAllowsManualRetryWithTheSameApproval() {
        MockWebServer().use { server ->
            var address = refused
            val session = server.session { listOf(address) }
            server.enqueue(rejectedCode())
            assertThrows(ConnectException::class.java) { session.exchange(attempt, callback) }
            assertEquals(0, server.requestCount)
            assertTrue(session.canRetryConnection())

            address = listening
            assertThrows(AuthorizationCodeRejected::class.java) { session.retryConnection() }
            server.assertOneExchange()
            assertFalse(session.canRetryConnection())
        }
    }

    @Test fun droppedReplyNeverReplaysAnApprovalOrOffersManualRetry() {
        MockWebServer().use { server ->
            // Leave another viable route available if the client incorrectly replays the POST.
            val session = server.session { listOf(listening, listening) }
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            server.enqueue(rejectedCode())
            assertThrows(IOException::class.java) { session.exchange(attempt, callback) }
            server.assertOneExchange()
            assertFalse(session.canRetryConnection())
        }
    }

    @Test fun redirectDoesNotForwardApprovalOrLeaveItRetryable() {
        MockWebServer().use { server ->
            val session = server.session { listOf(listening) }
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/other"))
            server.enqueue(rejectedCode())
            assertThrows(AccountServerError::class.java) { session.exchange(attempt, callback) }
            server.assertOneExchange()
            assertFalse(session.canRetryConnection())
        }
    }

    @Test fun ambiguousRefreshAndModelRequestsAreNotAutomaticallyReplayed() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            server.enqueue(rejectedCode())
            val saved = """{"refresh_token":"refresh","client_id":"client","expires_at":1}"""
            val session = AuthSession({ saved }, { error("Unexpected credential write") }, server.url("/"))
            assertThrows(IOException::class.java) { session.accessToken() }
            assertEquals(1, server.requestCount)
            val provider = SubscriptionProvider(server.url("/v1/"))
            assertThrows(IOException::class.java) { provider.respond("token", "model", "instructions", "request") }
            assertEquals(2, server.requestCount)
            assertEquals("/api/accounts/oauth/token", server.takeRequest().path)
            assertEquals("/v1/responses", server.takeRequest().path)
        }
    }

    @Test fun failureGuidanceDistinguishesBeforeAndAfterDeliveryWithoutLeakingDiagnostics() {
        val detail = "confidential-callback"
        val before = signInProblem(ConnectException(detail), finishing = true, retry = true, verifying = false)
        val after = signInProblem(java.net.SocketTimeoutException(detail), finishing = true, retry = false, verifying = false)
        val retry = Account.connectionFor(AccountState.SignedOut(before, canRetry = true))
        val fresh = Account.connectionFor(AccountState.SignedOut(after))
        assertEquals(SignInPhase.RETRY, retry.phase)
        assertTrue(retry.message.contains("Retry connection"))
        assertEquals(SignInPhase.READY, fresh.phase)
        assertTrue(fresh.message.contains("new approval"))
        assertTrue(fresh.message.contains("timed out"))
        assertFalse((retry.message + fresh.message).contains(detail))
    }
}
