package dev.parallax.app.discovery.topic

import dev.parallax.app.Action
import dev.parallax.app.Article
import dev.parallax.app.State
import dev.parallax.app.account.WebAnswer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class TopicDraft(
    val phrase: String, val from: String, val to: String, val language: String, val region: String, val searches: Int,
)

data class Explore(
    val session: Long, val run: TopicRun? = null,
    val draft: TopicDraft? = null, val selection: Set<String> = emptySet(),
    val reference: String? = null, val also: List<String> = emptyList(),
)

/** Owned by ReaderModel on the main dispatcher. No drafts or extracts go to saved state. */
internal class TopicSession(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<State>,
    private val generation: () -> Long,
    private val search: suspend (String, Long) -> WebAnswer,
    private val read: suspend (String) -> Article,
) {
    private var revision = 0L
    private var job: Job? = null
    fun open() {
        close()
        state.update { it.copy(explore = Explore(generation())) }
    }
    fun close() {
        revision++
        job?.cancel()
        state.update { it.copy(explore = null) }
    }
    fun cancel() {
        val current = state.value.explore ?: return
        val run = current.run ?: return
        if (run.stage != Stage.SEARCHING) return
        revision++
        job?.cancel()
        state.update { it.copy(explore = current.copy(run = run.copy(stage = Stage.CANCELLED, hits = emptyList()))) }
    }
    fun start(request: Action.SearchTopic) {
        val current = state.value.explore ?: return
        if (!state.value.connected || current.session != request.session || generation() != request.session) return
        job?.cancel()
        val run = TopicRun(request.query, ++revision)
        val engine = TopicSearch({ search(it, request.session) }, read)
        fun publish(result: TopicRun) {
            if (run.revision != revision || request.session != generation()) return
            state.update { it.copy(explore = Explore(request.session, result)) }
        }
        publish(run)
        job = scope.launch {
            try {
                val result = engine.run(run, ::publish)
                ensureActive()
                publish(result)
            } catch (cancelled: CancellationException) {
                if (run.revision == revision) close()
                throw cancelled
            } catch (_: Exception) {
                val last = state.value.explore?.run ?: run
                publish(last.copy(stage = if (last.hits.isEmpty()) Stage.FAILED else Stage.PARTIAL,
                    warnings = last.warnings + "Could not complete topic search."))
            }
        }
    }

    fun choose(action: Action.ReadTopic): Article? {
        val current = state.value.explore ?: return null
        val run = current.run ?: return null
        if (current.session != generation() || action.revision != run.revision ||
            run.stage !in listOf(Stage.COMPLETE, Stage.PARTIAL) || action.also.size > 8) return null
        val reference = run.hits.singleOrNull { it.url == action.url }?.article ?: return null
        val seen = mutableSetOf(reference.publisher)
        if (action.also.any { url ->
                val hit = run.hits.singleOrNull { it.url == url && it.access == Access.REPORT }
                hit == null || !seen.add(hit.publisher)
            }) return null
        state.update { it.copy(explore = current.copy(reference = reference.url, also = action.also.toList())) }
        return reference
    }
}
