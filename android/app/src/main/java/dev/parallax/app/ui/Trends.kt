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
import kotlinx.coroutines.*

@Composable
internal fun TrendPicker(region: String, pick: (String) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<List<Trend>?>(null) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val country = if (region == "BR") "Brazil" else "the United States"
    if (loading) {
        Link("Cancel loading trends", { job?.cancel(); loading = false })
    } else if (result == null) {
        Link("Trending in $country", { confirm = true })
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Load Google Trends?") },
        text = { Body("Request the public search trends feed for $country from Google. Google receives the country and your network address. Your draft, saved topics and history stay on this device.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            loading = true
            error = false
            job = scope.launch {
                try {
                    val data = regionalTrends(region)
                    ensureActive()
                    result = data
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ensureActive()
                    error = true
                } finally {
                    if (isActive) loading = false
                }
            }
        }) { Text("Load trends") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
    if (error) Body("Could not read the regional feed. You can still enter a topic.")
    result?.let { rows ->
        ParallaxSheet("Google Trends · $region", "Trending in $country", { result = null }) {
            Body("Recent search interest. Popularity does not establish accuracy. Choose a term to replace your draft question and review it before searching.")
            if (rows.isEmpty()) Body("No recent trends available.")
            rows.forEach { trend ->
                ActionRow(trend.title, { result = null; pick(trend.title) }, formatSavedAt(trend.published))
            }
        }
    }
}

@Composable
internal fun LocalTrends(state: State, act: (Action) -> Unit) {
    val rows = remember(state.follows) { activityChanges(state.follows) }
    var open by remember { mutableStateOf(false) }
    Link("Compare saved windows", { open = true })
    if (open) ParallaxSheet("Your topics", "More links in recent checks", { open = false }) {
        Body("Dated links in two consecutive equal windows for the same topic and search settings. Copies are screened. More links do not establish more independent reporting or public interest.")
        if (rows.isEmpty()) Body("No increase to show. Use the latest two complete checks in equal, back-to-back windows with no overlap. Move both dates so each window ends before the search day in UTC. In Library, look for Review next full window when available. The earlier check needs at least three reports.")
        rows.forEach { row ->
            Spacer(Modifier.height(12.dp))
            Eyebrow("${row.topic.region} · ${row.topic.language} · ${row.topic.days} days")
            ActionRow(row.topic.phrase, { open = false; act(Action.RevisitTopic(row.topic.id)) },
                "${row.prior.start} to ${row.prior.end} · ${row.prior.count} links\n${row.recent.start} to ${row.recent.end} · ${row.recent.count} links")
        }
    }
}
