package dev.parallax.app

import dev.parallax.app.discovery.Discovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import java.io.IOException
import kotlin.coroutines.coroutineContext

internal data class StoryUpdate(val story: Story, val archive: Boolean = false, val message: String = "")

// Changes in ranking, model output, dates or notes alone do not establish a new edition.
private fun Article.sameText(other: Article) =
    url == other.url && title == other.title && sentences == other.sentences &&
        pasted == other.pasted && restricted == other.restricted

private fun Story.hasNewText(previous: Story): Boolean {
    if (!seed.sameText(previous.seed)) return true
    val old = previous.sources.associateBy { it.url }
    return sources.any { source -> old[source.url]?.sameText(source) != true }
}

internal fun Story.recordComparison(result: Story, now: Long): StoryUpdate {
    val accepted = comparisonForSave(this, result).reuseResearch(this)
    val changed = accepted.hasNewText(this)
    // A partial repeat or a shuffled result must not discard earlier sources or detach Perspectives.
    if (!changed && (accepted.sources.size < sources.size || (perspectives != null && accepted.perspectives == null))) {
        return StoryUpdate(copy(notes = listOf("Kept the last comparison. No new reporting was found.") + result.notes))
    }
    return StoryUpdate(accepted.copy(
        savedAt = if (changed) now else savedAt, checkedAt = checkedAt,
        followed = followed, unread = unread || (changed && followed)
    ), archive = changed)
}

/** A deliberate Explore open can replace a restricted snapshot. Do not attach its old claims to new text. */
internal fun topicRead(previous: Story?, article: Article, now: Long): StoryUpdate {
    if (previous != null && previous.seed.restricted && !article.restricted)
        return StoryUpdate(Story(article, savedAt = now, followed = previous.followed, unread = previous.followed),
            archive = true, message = "Opened the readable report. Your earlier version is in Updates.")
    return recordRead(previous, article, now)
}

internal fun recordRead(previous: Story?, article: Article, now: Long): StoryUpdate {
    if (previous == null) return StoryUpdate(Story(article, savedAt = now))
    if (article == previous.seed) return StoryUpdate(previous)
    // A sign-in wall cannot replace a previously accessible or manually supplied copy.
    if (article.restricted && !previous.seed.restricted) return StoryUpdate(previous,
        message = "The publisher restricted access. Kept your saved article.")
    if (article.sameText(previous.seed)) return StoryUpdate(previous.copy(seed = article))
    if (previous.hasComparison && !article.pasted) return StoryUpdate(storyForRead(article, listOf(previous)))
    return StoryUpdate(Story(article, savedAt = now, followed = previous.followed,
        unread = previous.unread || previous.followed).reuseResearch(previous), archive = true)
}

internal suspend fun checkDevelopments(
    previous: Story,
    compare: Boolean,
    discovery: Discovery,
    complete: suspend (String, String) -> String,
    progress: (String) -> Unit,
    now: () -> Long = System::currentTimeMillis,
): StoryUpdate {
    val seed = previous.seed
    require(!previous.demo && (compare || !seed.pasted))
    val fresh = if (seed.pasted) seed else discovery.read(seed.url)
    if (fresh.url != seed.url) throw IOException("The original redirected to a different address. Kept your saved copy.")
    if (fresh.restricted && (!seed.restricted || !compare)) {
        throw IOException("The original is unavailable. Kept your saved copy.")
    }
    val original = if (fresh.restricted && fresh.title.isBlank()) fresh.copy(title = seed.title) else fresh
    val result = if (compare) {
        val found = discovery.compare(original, emptyList(), previous.sources.map { it.url }, progress)
        if (found.sources.isEmpty() || (previous.claims.isNotEmpty() && found.claims.isEmpty()) ||
            (previous.hasComparison && !found.hasComparison && found.perspectiveArticles().size < 2)) {
            throw IOException("Couldn’t verify fresh coverage. Kept your saved comparison. You can check the original separately.")
        }
        found
    } else Story(original)
    val changed = result.hasNewText(previous)
    if (!changed) {
        val missing = compare && result.sources.size < previous.sources.size
        return StoryUpdate(previous.copy(checkedAt = now(),
            notes = previous.notes.filterNot { it.startsWith("This article changed.") }), message = when {
            missing -> "Some reports couldn’t be matched again. Kept the last comparison."
            compare -> "No new wording found in the reports checked."
            else -> "The original headline and text are unchanged."
        })
    }
    var updated = result
    var message = if (!compare && previous.hasComparison)
        "The original changed. Your previous comparison is in Revisions." else "New reporting saved. Review What changed."
    if (compare && previous.perspectives != null && result.perspectiveArticles().size >= 2) {
        progress("Checking perspectives…")
        try {
            updated = result.copy(perspectives = analyzePerspectives(result, complete))
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            if (e !is IOException && e !is TimeoutCancellationException && e !is dev.parallax.app.account.AiFailure) throw e
            message = "New coverage saved. Perspectives couldn’t be refreshed. Your previous analysis is in Revisions."
        }
    }
    val time = now()
    return StoryUpdate(updated.reuseResearch(previous).copy(savedAt = time, checkedAt = time, followed = previous.followed,
        unread = previous.followed || previous.unread), archive = true, message)
}
