package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.discovery.topic.today
import dev.parallax.app.formatSavedAt

@Composable
internal fun TodayPage(state: State, act: (Action) -> Unit, library: () -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    var latest by rememberSaveable { mutableStateOf(false) }
    var unread by rememberSaveable { mutableStateOf(true) }
    val entries = remember(state.follows, latest) { today(state.follows, latest) }
    val visible = entries.filter { !unread || it.unread }
    val last = state.follows.filterNot { it.paused || it.muted }.maxOfOrNull { it.checks.first().time }
    WorkspaceFrame("Today", "Back to home", close) {
        LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Link("Open an article", close)
                    Link("Explore a topic", { act(Action.ExploreTopics) })
                    Link("Open Library", library)
                }
                Headline("Your topics")
                Body("From checks saved on this device. Up to 40 links per topic, including older discoveries.")
                last?.let { Body("Latest saved check · ${formatSavedAt(it)}") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(unread, { unread = !unread }, { Text("Unread only") }, Modifier.weight(1f))
                    FilterChip(latest, { latest = !latest }, { Text("Newest first") }, Modifier.weight(1f))
                }
                if (!latest) Body("Unread possible corrections and edits come first, followed by new links.")
                LocalTrends(state, act)
                if (state.error.isNotBlank()) Body(state.error)
                if (visible.isEmpty()) Body(if (last == null) "No active topics. Start in Explore and choose Follow this topic, or review followed topics in Library."
                    else if (entries.isEmpty()) "No saved links yet."
                    else "All caught up. Turn off Unread only to see earlier links.")
            }
            items(visible, key = { it.report.url }) { item ->
                val report = item.report
                val saved = state.history.firstOrNull { it.seed.url == report.url }
                var why by remember { mutableStateOf(false) }
                Rule(strong = true)
                Eyebrow(report.change + if (item.unread) " · Unread" else " · Read")
                Headline(report.title, size = 23)
                Body("${report.publisher} · Published ${report.date}")
                Body("Observed ${formatSavedAt(report.changed)}")
                if (report.change == "Possible correction") Body("A correction phrase appeared or changed. This may be a false alarm. Check the original for details. Saved articles keep their earlier text.")
                if (item.partial) Body("The latest check has incomplete coverage.")
                if (saved != null) Secondary("Read saved version", { act(Action.Open(saved)) })
                Link("Open original", { act(Action.Browse(report.url)) })
                Secondary(if (item.unread) "Mark read" else "Mark unread", { act(Action.MarkTopicRead(report, item.unread)) })
                Link(if (why) "Hide details" else "Why am I seeing this?", { why = !why })
                if (why) {
                    Body("This link appeared in a saved check. Text changes may reflect updates to page formatting.")
                    item.topics.forEach { topic ->
                        Body("${topic.phrase} · ${topic.region} · ${topic.language} · ${topic.days} days")
                        Body("Search saved ${formatSavedAt(topic.checks.first().time)}")
                        Link("Review new search", { act(Action.RevisitTopic(topic.id)) })
                        Link("Mute this topic", { act(Action.MuteTopic(topic.id, true)) })
                    }
                }
            }
        }
    }
}
