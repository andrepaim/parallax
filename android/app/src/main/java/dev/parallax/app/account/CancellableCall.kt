// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import kotlinx.coroutines.*
import okhttp3.Call
import java.util.concurrent.atomic.AtomicReference

/** Cancels a blocking transport immediately when its coroutine is cancelled. */
internal suspend fun <T> withCancellableCall(block: ((Call) -> Unit) -> T): T = withContext(Dispatchers.IO) {
    val current = AtomicReference<Call?>()
    val operation = currentCoroutineContext().job
    val cancellation = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { current.get()?.cancel() }
    }
    try {
        ensureActive()
        val result = block { call ->
            current.set(call)
            if (!operation.isActive) call.cancel()
        }
        ensureActive()
        result
    } catch (error: Exception) {
        ensureActive()
        throw error
    } finally { cancellation.cancel() }
}
