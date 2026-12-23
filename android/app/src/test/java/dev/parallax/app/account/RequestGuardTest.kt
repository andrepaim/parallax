// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class RequestGuardTest {
    private fun call() = OkHttpClient().newCall(Request.Builder().url("https://example.test/").build())

    @Test fun `disconnect cancels catalog request and rejects later response dispatch`() {
        val guard = RequestGuard()
        val operation = Job()
        val ticket = guard.begin(operation)
        val catalog = call()
        guard.onCall(ticket, catalog)
        guard.close()
        assertTrue(catalog.isCanceled())
        assertTrue(operation.isCancelled)
        val response = call()
        assertThrows(CancellationException::class.java) { guard.onCall(ticket, response) }
        assertTrue(response.isCanceled())
        assertThrows(CancellationException::class.java) { guard.check(ticket) }
        guard.end(ticket)
    }

    @Test fun `reconnecting never restores permission to an old request`() {
        val guard = RequestGuard()
        val old = guard.begin(Job())
        guard.close()
        assertThrows(ReauthorizationRequired::class.java) { guard.begin(Job()) }
        guard.open()
        assertThrows(CancellationException::class.java) { guard.check(old) }
        val fresh = guard.begin(Job())
        guard.check(fresh)
        guard.end(fresh)
        guard.end(old)
    }

    @Test fun `disconnect between response completion and delivery rejects delivery`() {
        val guard = RequestGuard()
        val ticket = guard.begin(Job())
        guard.check(ticket)
        guard.close()
        assertThrows(CancellationException::class.java) { guard.check(ticket) }
        guard.end(ticket)
    }
}
