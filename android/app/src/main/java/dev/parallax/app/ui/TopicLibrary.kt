package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.discovery.topic.*
import dev.parallax.app.formatSavedAt

@Composable
internal fun SaveTopic(state: State, run: TopicRun, act: (Action) -> Unit) {
    if (run.stage !in setOf(Stage.COMPLETE, Stage.PARTIAL)) return
    val saved = state.explore?.stored
    val prior = state.follows.firstOrNull { it.matches(run.query) }
    when {
        state.journalProblem -> Body("Review the topic storage problem in Library.")
        prior != null && run.query.end.toString() < prior.checks.first().end -> Body("This search ends before the latest saved check.")
        saved != null -> Body(saved)
        run.query.days() > 366 -> Body("To follow a topic, use a window of up to 366 days.")
        prior?.paused == true -> Body("Resume this topic in Library to save a new check.")
        prior == null && state.follows.size >= 12 -> Body("You follow 12 topics. Remove one in Library to add another.")
        else -> {
            var confirm by remember(run.revision, prior) { mutableStateOf(false) }
            Secondary(if (prior == null) "Follow this topic" else "Save this check", { confirm = true }, Modifier.fillMaxWidth())
            if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                title = { Text("Save on this device?") },
                text = { Body("Save the query, search settings, check counts and dated report links, titles, publishers and text fingerprints. Anyone using this reader can see them. Keep up to 40 links and 12 checks per topic. Future checks use the same number of days ending today. Each refresh needs your approval.") },
                confirmButton = { TextButton(onClick = {
                    confirm = false
                    act(Action.SaveTopic(run.revision, prior))
                }) { Text("Save check") } },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
        }
    }
}

@Composable
internal fun FollowedTopics(state: State, act: (Action) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ActionRow("Followed topics", { open = true }, "${state.follows.size} saved · manual checks")
    if (!open) return
    ParallaxSheet("Library", "Followed topics", { open = false }) {
        if (state.journalProblem) {
            Body("Followed topics could not be loaded. Retry or remove the unreadable journal. Your articles are stored separately.")
            Link("Retry", { act(Action.RecoverTopics(false)) })
            var reset by remember { mutableStateOf(false) }
            Link("Reset followed topics", { reset = true })
            if (reset) AlertDialog(onDismissRequest = { reset = false },
                title = { Text("Erase all followed topics and checks?") },
                confirmButton = { TextButton(onClick = {
                    reset = false
                    act(Action.RecoverTopics(true))
                }) { Text("Erase topics") } },
                dismissButton = { TextButton(onClick = { reset = false }) { Text("Cancel") } })
        } else if (state.follows.isEmpty()) Body("Search in Explore, then choose Follow this topic to keep a local record.")
        for (topic in state.follows) key(topic.id) {
            val latest = topic.checks.first()
            Rule()
            Headline(topic.phrase, size = 23)
            Body("${topic.language} · ${topic.region} · ${topic.days} days · ${topic.searches} searches")
            Body("Last saved ${formatSavedAt(latest.time)}" + if (latest.partial) " · Partial results" else "")
            Body("${latest.newCount} new · ${latest.changedCount} changed · ${latest.count} dated reports")
            if (!topic.paused) Secondary("Review new search", {
                open = false
                act(Action.RevisitTopic(topic.id))
            }, Modifier.fillMaxWidth())
            if (!topic.paused) topic.nextCompletedEnd(java.time.LocalDate.now(java.time.ZoneOffset.UTC))?.let { end ->
                Link("Review next full window through $end", {
                    open = false
                    act(Action.RevisitTopic(topic.id, nextWindow = true))
                })
            }
            var expanded by remember { mutableStateOf(false) }
            Link(if (expanded) "Hide reports" else "Saved links and checks", { expanded = !expanded })
            if (expanded) {
                for (check in topic.checks) Body("${check.start} – ${check.end} · Saved ${formatSavedAt(check.time)} · ${check.count} reports" +
                    if (check.partial) " · Partial" else "")
                for (item in topic.items) ActionRow(item.title, { act(Action.Browse(item.url)) },
                    "${item.publisher} · ${item.date} · " + if (item.changed == latest.time) item.change
                    else "Last changed ${formatSavedAt(item.changed)}", external = true)
            }
            WatchControls(topic, act)
            Link(if (topic.paused) "Resume" else "Pause", { act(Action.PauseTopic(topic.id, !topic.paused)) })
            Link(if (topic.muted) "Show in Today" else "Mute in Today", { act(Action.MuteTopic(topic.id, !topic.muted)) })
            var remove by remember { mutableStateOf(false) }
            Link("Delete topic", { remove = true })
            if (remove) AlertDialog(onDismissRequest = { remove = false },
                title = { Text("Delete this topic?") },
                text = { Body("Remove all saved links and checks for this topic. Articles saved in the reader stay in Library.") },
                confirmButton = { TextButton(onClick = {
                    remove = false
                    act(Action.RemoveTopic(topic.id))
                }) { Text("Delete") } },
                dismissButton = { TextButton(onClick = { remove = false }) { Text("Cancel") } })
            Spacer(Modifier.height(12.dp))
        }
    }
}
