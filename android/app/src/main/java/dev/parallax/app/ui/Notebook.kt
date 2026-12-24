package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State

@Composable
internal fun NotebookPage(state: State, act: (Action) -> Unit, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberHighlight()
    val entries = remember(state.history, state.library.highlights) { state.library.notebook(state.history) }
    val matches = remember(entries, query) {
        val words = query.folded().split(' ')
        entries.filter { it.containsAll(words) }
    }
    val list = rememberLazyListState()
    LaunchedEffect(query) { list.scrollToItem(0) }
    WorkspaceFrame("Notebook", "Back from notebook", close) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Field(query, { query = it.take(150) }, "Search highlights, notes or articles")
            Eyebrow("Private to this device", Modifier.padding(top = 8.dp))
            ReaderError(state.error)
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(horizontal = 20.dp)) {
            if (matches.isEmpty()) item {
                if (entries.isEmpty()) {
                    SectionTitle("No highlights yet", Modifier.padding(vertical = 12.dp))
                    Body("Open a saved article and choose Highlight a sentence in Reading options.")
                } else {
                    Body("No highlights match your search.")
                    Link("Clear search", { query = "" })
                }
            }
            items(matches) { entry ->
                val article = entry.story.seed
                val highlight = entry.highlight
                Rule()
                Eyebrow(article.publisher.ifBlank { "Saved article" }, Modifier.padding(top = 16.dp))
                SectionTitle(article.title.ifBlank { article.postAuthor ?: "Untitled article" },
                    Modifier.padding(vertical = 6.dp))
                if (!entry.current) Eyebrow("Earlier version", Modifier.padding(bottom = 6.dp))
                Snippet(highlight.quote)
                if (highlight.note.isNotBlank()) Body(highlight.note, Modifier.padding(top = 10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Link(if (entry.current) "Show in article" else "Open current story", {
                        act(Action.Open(entry.story, highlight.takeIf { entry.current }))
                    })
                    Link("Edit highlight", { editing = highlight })
                }
            }
        }
    }
    editing?.let { highlight ->
        HighlightEditor(highlight, true, act) { editing = null }
    }
}

private val highlightSaver = listSaver<Highlight?, Any>(
    save = { if (it == null) emptyList() else listOf(it.url, it.index, it.quote, it.note) },
    restore = { Highlight(it[0] as String, it[1] as Int, it[2] as String, it[3] as String) }
)

@Composable
internal fun rememberHighlight() = rememberSaveable(stateSaver = highlightSaver) { mutableStateOf<Highlight?>(null) }

@Composable
internal fun HighlightEditor(highlight: Highlight, saved: Boolean, act: (Action) -> Unit, close: () -> Unit) {
    var note by rememberSaveable(highlight) { mutableStateOf(highlight.note) }
    var removing by rememberSaveable(highlight) { mutableStateOf(false) }
    val valid = note.length <= MAX_NOTE_LENGTH
    ParallaxSheet("Notebook · Private to this device", if (saved) "Edit highlight" else "New highlight", close) {
        Snippet(highlight.quote, Modifier.padding(bottom = 14.dp))
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(),
            label = { Text("Personal note (optional)") }, minLines = 2, maxLines = 6,
            shape = RoundedCornerShape(12.dp), isError = !valid,
            supportingText = { Text("${note.length} / $MAX_NOTE_LENGTH") })
        Body("Notes stay out of ChatGPT requests and shared briefs.", Modifier.padding(vertical = 12.dp))
        Primary(if (saved) "Save changes" else "Save highlight", {
            act(Action.Organize(LibraryEdit.SaveHighlight(highlight.copy(note = note))))
            close()
        }, Modifier.fillMaxWidth(), valid)
        if (saved) Link("Remove highlight", { removing = true })
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove this highlight?") },
        text = { Body("This also deletes its note. The article will stay in your library.") },
        confirmButton = {
            TextButton(onClick = {
                act(Action.Organize(LibraryEdit.RemoveHighlight(highlight)))
                close()
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep highlight") } }
    )
}
