// SPDX-License-Identifier: GPL-3.0-only
package dev.parallax.app.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import okhttp3.Call

/** Disconnect invalidates both active transports and requests between their HTTP calls. */
internal class RequestGuard {
    internal class Ticket internal constructor(internal val generation: Long, internal val job: Job) {
        internal val calls = mutableSetOf<Call>()
    }
    private var generation = 0L
    private var accepting = true
    private val requests = mutableSetOf<Ticket>()
    @Synchronized fun generation() = generation
    @Synchronized fun isOpen() = accepting
    @Synchronized fun begin(job: Job): Ticket {
        if (!accepting) throw ReauthorizationRequired()
        job.ensureActive()
        return Ticket(generation, job).also { requests.add(it) }
    }
    @Synchronized fun check(ticket: Ticket) {
        ticket.job.ensureActive()
        if (!accepting || ticket.generation != generation) throw CancellationException("Account connection changed")
    }
    @Synchronized fun onCall(ticket: Ticket, call: Call) {
        try { check(ticket) } catch (error: Exception) { call.cancel(); throw error }
        ticket.calls.add(call)
    }
    @Synchronized fun end(ticket: Ticket) { requests.remove(ticket) }
    @Synchronized fun close() {
        accepting = false
        generation++
        requests.toList().forEach { ticket ->
            ticket.calls.forEach { it.cancel() }
            ticket.job.cancel(CancellationException("Account connection changed"))
        }
    }
    @Synchronized fun open() { accepting = true }
}
