package dev.parallax.app.discovery.topic

import dev.parallax.app.Article
import dev.parallax.app.discovery.PublicWeb
import java.time.Instant
import java.time.ZoneId

internal const val CHECK_INTERVAL = 24 * 60 * 60 * 1000L
data class Watch(val url: String, val alerts: Boolean, val id: String, val status: String = "Waiting for first check")

internal fun watchable(item: TopicItem): Boolean {
    val url = PublicWeb.cleanUrl(item.url)
    return url.query == null && url.toString() == item.url && !url.encodedPath.endsWith(".pdf", true)
}

internal fun FollowedTopic.due(time: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    !paused && watch != null && items.any { it.url == watch.url && watchable(it) } &&
        time - lastAttempt >= CHECK_INTERVAL && Instant.ofEpochMilli(time).atZone(zone).hour in 8..19

private val marker = Regex("""(?i)^(correction|corrected|errata|correção|corrigido|retificação|onde se lê)\b""")
internal fun Article.correctionMarker() = (listOf(title) + sentences).filter { marker.containsMatchIn(it.trim()) }
    .takeIf { it.isNotEmpty() }?.joinToString("\n")?.let(::digest).orEmpty()

// Null is an older journal without a baseline. An empty string means no phrase was found.
internal fun TopicItem.changeLabel(current: String): String =
    if (marker != null && current.isNotEmpty() &&
        (marker != current || !read && change == "Possible correction")) "Possible correction" else "Text changed"

internal fun FollowedTopic.finishWatch(reserved: FollowedTopic, article: Article?, time: Long): FollowedTopic {
    val active = watch ?: return this
    if (paused || reserved.watch != active || reserved.lastAttempt != lastAttempt) return this
    val old = items.singleOrNull { it.url == active.url } ?: return this
    if (reserved.items.singleOrNull { it.url == active.url }?.fingerprint != old.fingerprint) return this
    if (article == null || article.restricted || article.url != old.url || article.title.isBlank() || article.sentences.isEmpty())
        return copy(watch = active.copy(status = "Unavailable · saved text fingerprint retained"))
    val fingerprint = digest(article.title + "\n" + article.sentences.joinToString("\n"))
    val correction = article.correctionMarker().ifEmpty { old.marker.orEmpty() }
    if (fingerprint == old.fingerprint) return copy(
        items = items.map { if (it.url == old.url && old.marker == null) old.copy(marker = correction) else it },
        watch = active.copy(status = "No text change"))
    val label = old.changeLabel(correction)
    val next = old.copy(title = article.title.take(500), fingerprint = fingerprint, changed = time, change = label,
        read = false, marker = correction)
    return copy(items = items.map { if (it.url == old.url) next else it }, watch = active.copy(status = label))
}
