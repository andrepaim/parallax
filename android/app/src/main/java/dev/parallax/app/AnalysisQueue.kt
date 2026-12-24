package dev.parallax.app

import dev.parallax.app.account.SignInPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AnalysisStatus(val message: String, val active: Boolean = false)

// The ViewModel owns this queue. All jobs and status changes are coordinated on the main
// dispatcher. Only the worker callback runs on IO, independently of the currently open page.
internal class AnalysisQueue(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<State>,
    private val run: suspend (Story, AutoAnalysis, (String) -> Unit) -> String
) {
    private val jobs = mutableMapOf<String, Job>()
    private val slot = Mutex()

    private fun status(url: String, message: String, active: Boolean = false) {
        state.update { it.copy(analysis = it.analysis + (url to AnalysisStatus(message, active))) }
    }

    fun submit(action: Action, previous: Story?, story: Story, requested: ReaderSettings) {
        val url = story.seed.url
        if (action != Action.Read || previous != null || story.demo || story.seed.pasted || url.isBlank() ||
            !requested.automatic.enabled || url in jobs) return
        val current = state.value
        if (requested.automatic != current.settings.automatic || requested.preferredModel != current.settings.preferredModel) return
        if (!current.connected && current.signInPhase != SignInPhase.STARTING) {
            status(url, "Automatic analysis skipped. Connect ChatGPT to analyze a story.")
            return
        }
        status(url, if (jobs.isEmpty()) "Starting automatic analysis…" else "Waiting for automatic analysis…", true)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = currentCoroutineContext().job
            try {
                // On a cold launch the account may still be loading its saved session.
                if (!current.connected) withTimeoutOrNull(10_000) {
                    state.first { it.connected || it.signInPhase != SignInPhase.STARTING }
                }
                slot.withLock {
                    ensureActive()
                    if (!state.value.connected) {
                        status(url, "Automatic analysis skipped. Check your ChatGPT connection.")
                        return@withLock
                    }
                    val message = run(story, requested.automatic) { step ->
                        scope.launch {
                            if (jobs[url] === owner && owner.isActive) status(url, step, true)
                        }
                    }
                    ensureActive()
                    status(url, message)
                }
            } catch (cancelled: CancellationException) {
                if (jobs[url] === owner) status(url, "Automatic analysis stopped. Completed steps are saved.")
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                status(url, "Automatic analysis interrupted. Check your connection and available storage. You can retry individual steps.")
            } finally {
                if (jobs[url] === owner) jobs.remove(url)
            }
        }
        jobs[url] = job
        job.start()
    }

    fun cancel(url: String) {
        val job = jobs.remove(url) ?: return
        job.cancel()
        status(url, "Automatic analysis stopped. Completed steps are saved.")
    }

    fun forget(url: String) {
        cancel(url)
        state.update { it.copy(analysis = it.analysis - url) }
    }

    fun cancelAll() = jobs.keys.toList().forEach(::cancel)
}
