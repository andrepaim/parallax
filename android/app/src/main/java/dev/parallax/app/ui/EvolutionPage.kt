package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class EvolutionView(val label: String) {
    TIMELINE("Timeline"), CHANGES("What changed"), REVISIONS("Revisions")
}

@Composable
internal fun EvolutionPage(state: State, act: (Action) -> Unit, openAccount: () -> Unit, close: () -> Unit) {
    val story = state.story ?: return
    val busy = state.progress.isNotBlank()
    val versions = remember(story, state.previousVersions) { state.versions() }
    val result = remember(versions) { mutableStateOf<Evolution?>(null) }
    LaunchedEffect(versions) {
        result.value = withContext(Dispatchers.Default) { evolution(versions) }
    }
    val list = rememberLazyListState()
    val showTop by remember { derivedStateOf { list.firstVisibleItemIndex > 1 } }
    var view by rememberSaveable {
        mutableStateOf(if (story.unread) EvolutionView.CHANGES else EvolutionView.TIMELINE)
    }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable(versions) { mutableStateOf(emptyList<Int>()) }
    var selected by remember(versions) { mutableStateOf<SavedPassage?>(null) }
    val inspect: (SavedPassage) -> Unit = { selected = it }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to reader") }
                Headline("Story evolution", Modifier.weight(1f), size = 24)
                if (showTop) IconButton(onClick = { list.requestScrollToItem(0) }) {
                    Icon(Icons.Default.KeyboardArrowUp, "Back to top")
                } else Spacer(Modifier.size(48.dp))
            }
            Rule()
            ReaderProgress(state.progress, act)
            val data = result.value
            if (data == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            LazyColumn(state = list, contentPadding = PaddingValues(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 28.dp)) {
                item {
                    ReaderError(state.error)
                    if (state.checkMessage.isNotBlank()) {
                        Body(state.checkMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            .padding(bottom = 8.dp), LocalPalette.current.ink)
                    }
                    StoryControls(story, busy, act) { confirming = true }
                }
                item {
                    FlowRow(Modifier.selectableGroup().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EvolutionView.entries.forEach { option ->
                            Choice(option.label, view == option, { view = option })
                        }
                    }
                }
                when (view) {
                    EvolutionView.TIMELINE -> timeline(data, versions, inspect)
                    EvolutionView.CHANGES -> {
                        item {
                            if (story.unread && !story.demo) {
                                Secondary("Mark as read", { act(Action.MarkReviewed) }, enabled = !busy)
                                Spacer(Modifier.height(12.dp))
                            }
                            Body(when {
                                versions.size < 2 -> "There’s one saved version. Check again to compare it with later coverage."
                                data.changes.isEmpty() -> "No supported changes found since the previous save."
                                else -> "Highlights since the previous save. Each report is compared with its last readable copy. Tap a passage to check the report."
                            })
                            if (versions.size >= 2) {
                                Eyebrow("Earlier · ${versions.label(versions[versions.lastIndex - 1])}", Modifier.padding(top = 8.dp))
                                Eyebrow("Latest · ${versions.label(story)}")
                                Body("A failed request can’t tell us whether a publisher removed text.",
                                    Modifier.padding(vertical = 8.dp))
                            }
                        }
                        changes(data.changes, versions, inspect)
                    }
                    EvolutionView.REVISIONS -> revisions(data, versions, inspect, expanded,
                        toggle = { expanded = if (it in expanded) expanded - it else expanded + it },
                        open = { act(Action.ViewVersion(it)) })
                }
            }
        }
    }
    selected?.let { SavedReport(it, versions.label(it.story), act) { selected = null } }
    if (confirming && !busy && !story.demo) {
        CheckOptions(story, state, close = { confirming = false }, account = {
            confirming = false
            openAccount()
        }) { compare ->
            confirming = false
            view = EvolutionView.CHANGES
            list.requestScrollToItem(0)
            act(Action.CheckDevelopments(compare))
        }
    }
}

@Composable
private fun StoryControls(story: Story, busy: Boolean, act: (Action) -> Unit, check: () -> Unit) {
    val checked = formatSavedAt(story.checkedAt)
    val status = when {
        story.demo -> "Fictional example · Works offline"
        checked != null -> "Last successful check · $checked"
        else -> "No successful check recorded"
    }
    Snippet(story.seed.title.ifBlank { story.seed.publisher })
    Eyebrow(status, Modifier.padding(vertical = 6.dp))
    if (story.seed.restricted) Body("Only public details were saved for the original.")
    if (story.unread) SectionTitle("Unread changes", Modifier.padding(bottom = 6.dp))
    if (!story.demo) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Primary("Check for developments", check, enabled = !busy)
            Secondary(if (story.followed) "Unfollow" else "Follow", { act(Action.ToggleFollow) }, enabled = !busy)
        }
        if (story.followed) Eyebrow("Following on Home · Checks run only when you ask.", Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun CheckOptions(story: Story, state: State, close: () -> Unit, account: () -> Unit, check: (Boolean) -> Unit) {
    val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
    val pasted = story.seed.pasted
    ParallaxSheet("Manual check", "Check for developments?", close) {
        if (pasted) {
            Body("Parallax will keep your pasted text and skip the original page.")
        } else {
            Body("Parallax will request the original page from ${story.seed.publisher.ifBlank { "the publisher" }}. " +
                "You can check just that page without ChatGPT. If it changes, earlier comparisons stay in Revisions.")
            Spacer(Modifier.height(12.dp))
            Secondary("Check original only", { check(false) }, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(20.dp))
        SectionTitle("Search and compare with ChatGPT")
        Spacer(Modifier.height(6.dp))
        val link = if (pasted) "the original site’s host name and excerpts from your pasted text"
            else "the original URL without query parameters or just the site’s host name"
        Body("Parallax will also request previous matches and new reports from publishers. " +
            "For this check, ChatGPT ($model) will receive $link, event details, headlines and accessible excerpts. " +
            "These requests may count toward your plan. Coverage may be incomplete.")
        if (story.perspectives != null) {
            Body("If the reports change, this includes an extra ChatGPT request to update Perspectives.",
                Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        if (state.connected) Primary("Check with ChatGPT", { check(true) }, Modifier.fillMaxWidth())
        else Primary("Connect ChatGPT", account, Modifier.fillMaxWidth())
        Link("Cancel", close, Modifier.fillMaxWidth())
    }
}
