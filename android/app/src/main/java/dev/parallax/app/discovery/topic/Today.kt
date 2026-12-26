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
        val same = group.map { it.second }.filter { it.fingerprint == latest.fingerprint }
        val prior = group.map { it.second }.filter { it.fingerprint != latest.fingerprint && it.changed < latest.changed }
            .maxOfOrNull { it.changed }
        val first = same.filter { prior == null || it.changed > prior }.minBy { it.changed }
        val display = when {
            same.any { it.change == "Possible correction" } -> first.copy(change = "Possible correction")
            prior != null || same.any { it.change == "Text changed" } -> first.copy(change = "Text changed")
            else -> first
        }
        TodayItem(display, group.map { it.first }, same.none { it.read })
    }
    val recent = compareByDescending<TodayItem> { it.report.changed }.thenBy { it.report.url }
    if (chronological) return entries.sortedWith(recent)
    return entries.sortedWith(compareByDescending<TodayItem> { it.unread }
        .thenByDescending { it.report.change == "Possible correction" }
        .thenByDescending { it.report.change == "Text changed" }.then(recent))
}

internal fun List<FollowedTopic>.markRead(item: TopicItem, read: Boolean) = map { topic ->
    topic.copy(items = topic.items.map {
        if (it.url == item.url && it.fingerprint == item.fingerprint) it.copy(read = read) else it
    })
}

/** Inherit only an exact, previously reviewed version. Changes get a new unread flag. */
internal fun FollowedTopic.withReadState(rows: List<FollowedTopic>): FollowedTopic {
    val earlier = rows.flatMap { it.items }.groupBy { it.url to it.fingerprint }
    return copy(items = items.map { item ->
        val matches = earlier[item.url to item.fingerprint].orEmpty()
        if (matches.any { it.read }) item.copy(read = true) else item
    })
}
