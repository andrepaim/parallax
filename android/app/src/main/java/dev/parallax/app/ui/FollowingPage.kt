package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.CheckOutcome
import dev.parallax.app.State
import dev.parallax.app.canCheckOriginal

@Composable
internal fun FollowingPage(state: State, act: (Action) -> Unit, close: () -> Unit) {
    val following = state.history.filter { it.followed }
    val eligible = following.filter { it.canCheckOriginal }.map { it.seed.url }
    val busy = state.progress.isNotEmpty()
    var excluded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val urls = eligible.filterNot { it in excluded }
    fun exit() {
        if (busy) act(Action.Cancel)
        close()
    }
    BackHandler { exit() }
    WorkspaceFrame("Check followed stories", "Back to home", ::exit) {
        ReaderProgress(state.progress, act)
        LazyColumn(contentPadding = PaddingValues(20.dp)) {
            item {
                ReaderError(state.error)
                Body("Check the selected originals with their publishers or X. No ChatGPT requests. If the text changes, the previous copy and comparison move to Revisions.")
                if (eligible.isEmpty()) Body("Follow a public article to check its original. Pasted copies stay on this device.",
                    Modifier.padding(top = 12.dp))
                if (!busy && eligible.isNotEmpty()) {
                    Link(if (urls.size == eligible.size) "Clear selection" else "Select all", {
                        excluded = if (urls.size == eligible.size) eligible else emptyList()
                    })
                    Primary("Check selected (${urls.size})", { act(Action.CheckFollowing(urls)) },
                        Modifier.fillMaxWidth(), urls.isNotEmpty())
                }
                if (state.checks.isNotEmpty()) {
                    SectionTitle("Latest check", Modifier.padding(top = 20.dp))
                    val counts = following.mapNotNull { state.checks[it.seed.url] }.groupingBy { it }.eachCount()
                    Body("${counts[CheckOutcome.CHANGED] ?: 0} changed · ${counts[CheckOutcome.UNCHANGED] ?: 0} unchanged · " +
                        "${counts[CheckOutcome.UNAVAILABLE] ?: 0} unavailable")
                }
                Spacer(Modifier.height(16.dp))
                Rule(strong = true)
            }
            items(following, key = { it.seed.url }) { story ->
                val url = story.seed.url
                val status = when (if (story.canCheckOriginal) state.checks[url] else CheckOutcome.SKIPPED) {
                    CheckOutcome.CHANGED -> "Changed · Previous copy in Revisions"
                    CheckOutcome.UNCHANGED -> "Unchanged"
                    CheckOutcome.UNAVAILABLE -> "Unavailable · Saved copy kept"
                    CheckOutcome.SKIPPED -> "Skipped · Pasted copy"
                    null -> null
                }
                Row(Modifier.fillMaxWidth().toggleable(url in urls, enabled = !busy && story.canCheckOriginal,
                    role = Role.Checkbox) { add -> excluded = if (add) excluded - url else excluded + url }
                    .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow(story.seed.publisher)
                        Snippet(story.seed.title.ifBlank { "Restricted article" }, Modifier.padding(top = 4.dp))
                        if (status != null) Body(status, Modifier.padding(top = 6.dp))
                    }
                    Checkbox(url in urls, onCheckedChange = null, enabled = !busy && story.canCheckOriginal)
                }
                if (!busy && status != null) Link("Open saved story", { act(Action.Open(story)) })
                Rule()
            }
        }
    }
}
