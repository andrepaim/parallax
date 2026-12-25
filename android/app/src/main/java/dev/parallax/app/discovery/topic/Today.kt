package dev.parallax.app.discovery.topic

data class TodayItem(
    val report: TopicItem, val topics: List<FollowedTopic>, val unread: Boolean,
) {
    val partial get() = topics.any { it.checks.first().partial }
}

/** A new observation of the same URL replaces the old card across topics, never its history. */
internal fun today(follows: List<FollowedTopic>, chronological: Boolean = false): List<TodayItem> {
    val active = follows.filterNot { it.paused || it.muted }
    val pairs = active.flatMap { topic -> topic.items.map { topic to it } }
    val entries = pairs.groupBy { it.second.url }.values.map { group ->
        val latest = group.maxBy { it.second.changed }.second
        TodayItem(latest, group.map { it.first }, group.any {
            it.second.fingerprint == latest.fingerprint && !it.second.read
        })
    }
    val recent = compareByDescending<TodayItem> { it.report.changed }.thenBy { it.report.url }
    if (chronological) return entries.sortedWith(recent)
    return entries.sortedWith(compareByDescending<TodayItem> { it.unread }
        .thenByDescending { it.report.change == "Text changed" }.then(recent))
}

internal fun List<FollowedTopic>.markRead(item: TopicItem, read: Boolean) = map { topic ->
    topic.copy(items = topic.items.map {
        if (it.url == item.url && it.fingerprint == item.fingerprint) it.copy(read = read) else it
    })
}
