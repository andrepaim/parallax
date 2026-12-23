package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State

@Composable
internal fun PublisherPage(
    state: State, act: (Action) -> Unit, openAccount: () -> Unit, initialPublisher: String?, close: () -> Unit
) {
    val story = state.story ?: return
    val names = story.researchPublishers()
    var selected by rememberSaveable(initialPublisher, names) {
        mutableStateOf(initialPublisher?.takeIf { it in names } ?: names.firstOrNull().orEmpty())
    }
    val profile = story.profileFor(selected)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirming by rememberSaveable(selected) { mutableStateOf(false) }
    var inspecting by rememberSaveable(selected) { mutableStateOf<PublisherField?>(null) }
    val busy = state.progress.isNotBlank()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back from publisher profiles") }
                Headline("Publisher profiles", size = 24)
            }
            Rule()
            ReaderProgress(state.progress, act)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 28.dp)) content@{
                ReaderError(state.error)
                if (names.isEmpty()) {
                    Body("No publisher identified for this story.")
                    return@content
                }
                if (story.demo) Eyebrow("Fictional example · Sample mastheads")
                else Eyebrow("Publisher domain")
                Headline(selected, Modifier.padding(top = 4.dp), size = 28)
                if (names.size > 1 && !busy) Link("Change publisher", { choosing = true })
                Spacer(Modifier.height(8.dp))
                when {
                    profile != null -> {
                        profile.researchedAt?.let { Eyebrow("Researched ${formatSavedAt(it)}") }
                        Body("Open a detail to read its source. Ownership and policies can change.")
                    }
                    story.demo -> Body("This example includes mastheads for The Harbor Post and Metro Ledger.")
                    else -> Body("Search public pages for ownership, funding and newsroom policies. ChatGPT can miss or misread a disclosure.")
                }
                if (!story.demo && !busy) {
                    Spacer(Modifier.height(12.dp))
                    if (!state.connected) Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
                    else Primary(if (profile == null) "Research publisher" else "Research again",
                        { confirming = true }, Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(20.dp))
                Rule(strong = true)
                for (field in PublisherField.entries) {
                    val finding = profile?.get(field)
                    if (finding == null) {
                        Column(Modifier.padding(vertical = 10.dp)) {
                            SectionTitle(field.label)
                            Eyebrow("Unknown", Modifier.padding(top = 4.dp))
                        }
                        Rule()
                    } else ActionRow(field.label, { inspecting = field }, finding.value)
                }
                Spacer(Modifier.height(16.dp))
                Body("Unknown means there’s no clear passage saved here. A published policy alone can’t show how a newsroom applies it.")
            }
        }
    }
    if (choosing) ParallaxSheet("Publisher profiles", "Choose a publisher", { choosing = false }) {
        for (name in names) ActionRow(name, {
            selected = name
            choosing = false
        }, if (name == selected) "Selected" else null)
    }
    inspecting?.let { field ->
        profile?.get(field)?.let { fact ->
            ParallaxSheet(selected, field.label, { inspecting = null }) {
                PublisherEvidence(fact, story.demo, act)
            }
        }
    }
    if (confirming && state.connected && !story.demo && !busy) {
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Research publisher?", fontFamily = Newsreader) },
            text = {
                Body("Parallax sends $selected to ChatGPT for web search. Your device opens up to six public pages and sends their domains, titles, dates and up to 4,000 characters of text each to ChatGPT for analysis. " +
                    "Both requests use $model and count toward your plan. " +
                    if (profile == null) "Results are saved with this story on this device."
                    else "A new profile will replace the saved one, including any fields now unknown.",
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    act(Action.ResearchPublisher(selected))
                }) { Text("Send and research") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Not now") } }
        )
    }
}

@Composable
internal fun PublisherEvidence(fact: PublisherFinding, demo: Boolean, act: (Action) -> Unit) {
    Snippet("“${fact.passage}”")
    Spacer(Modifier.height(12.dp))
    Eyebrow(listOf(fact.title, fact.date ?: "Date unknown").joinToString(" · "))
    if (demo) Eyebrow("Fictional source")
    else if (fact.url.isNotBlank()) ActionRow("Open source", { act(Action.Browse(fact.url)) }, fact.url, external = true)
}
