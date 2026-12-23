package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State

@Composable
internal fun LibrarySearchPage(state: State, initialShelf: Long?, act: (Action) -> Unit, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var publisher by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableStateOf("") }
    var until by rememberSaveable { mutableStateOf("") }
    var evidence by rememberSaveable { mutableStateOf(EvidenceFilter.ANY) }
    var shelf by rememberSaveable { mutableStateOf(initialShelf) }
    var filters by rememberSaveable { mutableStateOf(false) }
    val base = LibraryQuery(text, shelf, publisher, language, from, until, evidence)
    var limit by rememberSaveable(base) { mutableIntStateOf(60) }
    val query = base.copy(limit = limit)
    val list = rememberLazyListState()
    var inspecting by remember(query) { mutableStateOf<LibraryHit?>(null) }
    val results = state.search?.takeIf { it.query == query }
    val invalid = query.dateError()
    val active = listOfNotNull(state.library.shelves.find { it.id == shelf }?.name, publisher, language,
        from.takeIf { it.isNotBlank() }?.let { "From $it" }, until.takeIf { it.isNotBlank() }?.let { "To $it" },
        evidence.takeIf { it != EvidenceFilter.ANY }?.label).filter(String::isNotBlank)
    val latest by rememberUpdatedState(act)
    LaunchedEffect(query, state.history, state.library) { latest(Action.SearchLibrary(query)) }
    LaunchedEffect(base) { list.scrollToItem(0) }
    DisposableEffect(Unit) { onDispose { latest(Action.SearchLibrary(null)) } }
    WorkspaceFrame("Search saved articles", "Back from search", close) {
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) {
            Field(text, { text = it.take(150) }, "Search words, tags or publishers")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Link(if (active.isEmpty()) "Filters" else "Filters (${active.size})", { filters = true })
                if (active.isNotEmpty()) Link("Clear filters", {
                    from = ""; until = ""; language = ""; publisher = ""; shelf = null; evidence = EvidenceFilter.ANY
                })
            }
            if (active.isNotEmpty()) Eyebrow(active.joinToString(" · "), Modifier.padding(bottom = 8.dp))
            ReaderError(state.error)
            Rule(strong = true)
        }
        val hits = results?.hits.orEmpty()
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
            item {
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
    if (filters) ParallaxSheet("Search saved articles", "Filters", { filters = false }) {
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
        Primary("Show results", { filters = false }, Modifier.fillMaxWidth().padding(top = 18.dp), invalid == null)
    }
}
