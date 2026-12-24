package dev.parallax.app

import dev.parallax.app.discovery.Discovery
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

enum class CheckOutcome { CHANGED, UNCHANGED, UNAVAILABLE, SKIPPED }

internal val Story.canCheckOriginal get() = followed && !demo && !seed.pasted && seed.url.isNotBlank()

// Resolve only saved originals. A selection never supplies an arbitrary address to the transport.
internal suspend fun checkFollowing(
    history: List<Story>,
    selected: List<String>,
    discovery: Discovery,
    progress: (Int, Int) -> Unit,
    finish: suspend (Story, CheckOutcome, StoryUpdate?) -> Unit
) {
    val stories = history.associateBy { it.seed.url }
    val queue = selected.distinct().mapNotNull(stories::get)
    for ((index, story) in queue.withIndex()) {
        coroutineContext.ensureActive()
        progress(index + 1, queue.size)
        if (!story.canCheckOriginal) {
            finish(story, CheckOutcome.SKIPPED, null)
            continue
        }
        val result = try {
            checkDevelopments(story, false, discovery, { _, _ -> error("Original checks never request AI") }, {})
        } catch (_: TimeoutCancellationException) {
            coroutineContext.ensureActive()
            null
        } catch (_: IOException) {
            null
        }
        coroutineContext.ensureActive()
        val status = when {
            result == null -> CheckOutcome.UNAVAILABLE
            result.archive -> CheckOutcome.CHANGED
            else -> CheckOutcome.UNCHANGED
        }
        finish(story, status, result)
    }
}
