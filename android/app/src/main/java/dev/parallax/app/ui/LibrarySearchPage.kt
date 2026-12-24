package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State

private enum class SearchSheet { FILTERS, SAVE, SAVED }

private fun LibraryQuery.filters(library: Library) = listOfNotNull(
    shelf?.let { id -> library.shelves.find { it.id == id }?.name ?: "Unavailable collection" },
    publisher, language, from.takeIf { it.isNotBlank() }?.let { "From $it" },
    until.takeIf { it.isNotBlank() }?.let { "To $it" }, evidence.takeIf { it != EvidenceFilter.ANY }?.label
).filter(String::isNotBlank)

private fun LibraryQuery.description(library: Library) = listOfNotNull(
    text.takeIf { it.isNotBlank() }?.let { "“$it”" }, "All collections".takeIf { shelf == null }
).plus(filters(library)).joinToString(" · ")

@Composable
internal fun LibrarySearchPage(state: State, initialShelf: Long?, act: (Action) -> Unit, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var publisher by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    var evidence by rememberSaveable { mutableStateOf(EvidenceFilter.ANY) }
    var shelf by rememberSaveable { mutableStateOf(initialShelf) }
    var sheet by rememberSaveable { mutableStateOf<SearchSheet?>(null) }
    var rerun by remember { mutableIntStateOf(0) }
    val dismiss = { sheet = null }
    val library = state.library
    val base = LibraryQuery(text, shelf, publisher, language, from, until, evidence)
    var limit by rememberSaveable(base) { mutableIntStateOf(60) }
    val query = base.copy(limit = limit)
    val list = rememberLazyListState()
    var inspecting by remember(query) { mutableStateOf<LibraryHit?>(null) }
    val invalid = query.searchError(library.shelves)
    val results = state.search?.takeIf { invalid == null && it.query == query }
    val active = base.filters(library)
    val saved = library.searches.find { it.query == base }
    val latest by rememberUpdatedState(act)
    LaunchedEffect(query, state.history, library, rerun) { latest(Action.SearchLibrary(query.takeIf { invalid == null })) }
    LaunchedEffect(base, rerun) { list.scrollToItem(0) }
    DisposableEffect(Unit) { onDispose { latest(Action.SearchLibrary(null)) } }
    WorkspaceFrame("Search saved articles", "Back from search", close) {
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) {
            Field(text, { text = it.take(150) }, "Search words, tags or publishers")
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Link(if (active.isEmpty()) "Filters" else "Filters (${active.size})", { sheet = SearchSheet.FILTERS })
                if (base.hasCriteria() && invalid == null && saved == null)
                    Link("Save search", { sheet = SearchSheet.SAVE })
                Link("Saved searches", { sheet = SearchSheet.SAVED })
            }
            ReaderError(state.error)
            Rule(strong = true)
        }
        val hits = results?.hits.orEmpty()
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
            item {
                if (saved != null) SectionTitle(saved.name, Modifier.padding(bottom = 6.dp))
                if (active.isNotEmpty()) Eyebrow(active.joinToString(" · "), Modifier.padding(bottom = 8.dp))
                Body(when {
                    invalid != null -> invalid
                    results == null -> "Searching on this device…"
                    hits.isEmpty() -> "No matches. Try fewer words or change the filters."
                    else -> "${hits.size}${if (results.more) "+" else ""} matches · Current and earlier copies"
                }, Modifier.padding(bottom = 14.dp))
            }
            items(hits) { hit ->
                val origin = listOfNotNull(if (hit.older) "Earlier version" else null, hit.kind, hit.publisher,
                    hit.date, hit.page).joinToString(" · ")
                ActionRow(hit.text.take(250) + if (hit.text.length > 250) "…" else "", { inspecting = hit }, origin)
            }
            if (results?.more == true) item { Link("Show more results", { limit += 60 }) }
        }
    }
    inspecting?.let { hit ->
        ParallaxSheet(if (hit.older) "Earlier version · ${hit.kind}" else hit.kind,
            hit.sourceTitle.ifBlank { hit.publisher }, { inspecting = null }) {
            Eyebrow(listOfNotNull(hit.publisher, hit.date, hit.page).joinToString(" · "))
            formatSavedAt(hit.savedAt)?.let { Eyebrow("Saved $it", Modifier.padding(top = 5.dp)) }
            hit.before?.let { Body(it, Modifier.padding(top = 14.dp)) }
            Snippet(hit.text, Modifier.padding(vertical = 14.dp))
            hit.after?.let { Body(it) }
            if (hit.sourceUrl.isNotBlank()) ActionRow("Open publisher page", { act(Action.Browse(hit.sourceUrl)) }, external = true)
            state.history.firstOrNull { it.seed.url == hit.storyUrl }?.let { story ->
                ActionRow("Open current story", { inspecting = null; act(Action.Open(story)) }, story.seed.title)
            }
        }
    }
    if (sheet == SearchSheet.SAVE) SaveSearchSheet(base, library, dismiss) { name ->
        act(Action.Organize(LibraryEdit.SaveSearch(name, base)))
        dismiss()
    }
    if (sheet == SearchSheet.SAVED) SavedSearchesSheet(library, dismiss, remove = { id ->
        act(Action.Organize(LibraryEdit.RemoveSearch(id)))
    }) { search ->
        text = search.text
        shelf = search.shelf
        publisher = search.publisher
        language = search.language
        from = search.from
        until = search.until
        evidence = search.evidence
        limit = search.limit
        rerun++
        dismiss()
    }
    if (sheet == SearchSheet.FILTERS) ParallaxSheet("Search saved articles", "Filters", dismiss) {
        if (active.isNotEmpty()) Link("Clear filters", {
            from = ""; until = ""; language = ""; publisher = ""; shelf = null; evidence = EvidenceFilter.ANY
        })
        Field(publisher, { publisher = it.take(100) }, "Publisher")
        SectionTitle("Publication dates", Modifier.padding(top = 16.dp))
        Body("Use YYYY-MM-DD. Undated items are excluded when filtering by date.")
        Field(from, { from = it.take(10) }, "From")
        Field(until, { until = it.take(10) }, "To")
        if (invalid != null) Body(invalid)
        SectionTitle("Detected language", Modifier.padding(top = 16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (name in listOf("", "English", "Português"))
                Choice(name.ifEmpty { "All" }, language == name, { language = name })
        }
        SectionTitle("Evidence quality", Modifier.padding(top = 16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EvidenceFilter.entries.forEach { Choice(it.label, evidence == it, { evidence = it }) }
        }
        if (state.library.shelves.isNotEmpty()) {
            SectionTitle("Collection", Modifier.padding(top = 16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("All collections", shelf == null, { shelf = null })
                state.library.shelves.forEach { item -> Choice(item.name, shelf == item.id, { shelf = item.id }) }
            }
        }
        Primary("Show results", dismiss, Modifier.fillMaxWidth().padding(top = 18.dp), invalid == null)
    }
}

@Composable
private fun SaveSearchSheet(query: LibraryQuery, library: Library, close: () -> Unit, save: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val clean = name.cleanName()
    val normalized = clean.folded()
    val error = query.searchError(library.shelves) ?: when {
        library.searches.any { it.name.folded() == normalized } -> "Choose a different name. That search already exists."
        name.isNotEmpty() && normalized.isEmpty() -> "Enter a name for this search."
        else -> null
    }
    ParallaxSheet("On this device", "Save search", close) {
        Body(query.description(library), Modifier.padding(bottom = 14.dp))
        Field(name, { name = it.take(60) }, "Search name")
        if (error != null) Body(error, Modifier.padding(top = 8.dp))
        Primary("Save", { save(clean) }, Modifier.fillMaxWidth().padding(top = 16.dp),
            error == null && normalized.isNotEmpty() && query.hasCriteria())
    }
}

@Composable
private fun SavedSearchesSheet(library: Library, close: () -> Unit, remove: (Long) -> Unit, run: (LibraryQuery) -> Unit) {
    var removing by rememberSaveable { mutableStateOf<Long?>(null) }
    ParallaxSheet("On this device", "Saved searches", close) {
        if (library.searches.isEmpty()) Body("No saved searches yet. Enter words or choose a filter, then tap Save search.")
        else Body("Tap a search to run it again in your current library.", Modifier.padding(bottom = 12.dp))
        for (search in library.searches) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    ActionRow(search.name, { run(search.query) }, search.query.description(library))
                }
                IconButton(onClick = { removing = search.id }) {
                    Icon(Icons.Default.Delete, "Remove saved search ${search.name}")
                }
            }
        }
    }
    library.searches.find { it.id == removing }?.let { search ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Headline("Remove saved search?", size = 24) },
            text = { Body("Remove “${search.name}” from saved searches? Your articles and collections will stay in the library.") },
            confirmButton = { Link("Remove", { removing = null; remove(search.id) }) },
            dismissButton = { Link("Cancel", { removing = null }) }
        )
    }
}
