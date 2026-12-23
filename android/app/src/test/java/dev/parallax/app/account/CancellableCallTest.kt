// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class CancellableCallTest {
    @Test fun `cancelling a coroutine immediately closes its blocked HTTP call`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val transport = AtomicReference<Call?>()
            val request = launch(Dispatchers.Default) {
                withCancellableCall { onCall ->
                    val call = OkHttpClient().newCall(Request.Builder().url(server.url("/responses")).build())
                    transport.set(call)
                    onCall(call)
                    call.execute().use { it.body?.string() }
                }
            }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            withTimeout(3000) { request.cancelAndJoin() }
            assertTrue(requireNotNull(transport.get()).isCanceled())
        }
    }
}
