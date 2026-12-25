package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun WorkspaceFrame(title: String, back: String?, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (back != null) {
                    IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, back) }
                    Headline(title, size = 24)
                } else Headline(title, Modifier.padding(start = 14.dp), size = 28)
            }
            Rule()
            content()
        }
    }
}

@Composable
private fun NameEditor(library: Library, shelf: Shelf?, save: (String) -> Unit) {
    var name by rememberSaveable(shelf?.id) { mutableStateOf(shelf?.name.orEmpty()) }
    val normalized = name.folded()
    val duplicate = library.shelves.any { it.id != shelf?.id && it.name.folded() == normalized }
    Field(name, { name = it.take(60) }, "Collection name")
    if (duplicate) Body("This name is already in use.", Modifier.padding(top = 8.dp))
    Spacer(Modifier.height(12.dp))
    Primary(if (shelf == null) "Create collection" else "Save name", { save(name.cleanName()) },
        Modifier.fillMaxWidth(), normalized.isNotEmpty() && !duplicate)
}

@Composable
internal fun OrganizeSheet(story: Story, library: Library, act: (Action) -> Unit, close: () -> Unit) {
    val url = story.seed.url
    val mark = library[url]
    var creating by rememberSaveable { mutableStateOf(false) }
    var tags by rememberSaveable(url, mark.tags) { mutableStateOf(mark.tags.joinToString(", ")) }
    fun edit(change: LibraryEdit) = act(Action.Organize(change))
    ParallaxSheet("Library", "Save article", close) {
        if (creating) {
            NameEditor(library, null) {
                edit(LibraryEdit.Create(it, url))
                creating = false
            }
            Link("Cancel", { creating = false })
        } else {
            Snippet(story.seed.title)
            SectionTitle("Save to", Modifier.padding(top = 16.dp, bottom = 6.dp))
            val queued = url in library.queue
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Bookmarks", mark.bookmarked, { edit(LibraryEdit.Bookmark(url, !mark.bookmarked)) })
                Choice("Reading queue", queued, { edit(LibraryEdit.Queue(url, !queued)) })
                library.shelves.forEach { shelf ->
                    val member = shelf.id in mark.shelves
                    Choice(shelf.name, member, { edit(LibraryEdit.Include(shelf.id, url, !member)) })
                }
            }
            Link("New collection", { creating = true })
            Spacer(Modifier.height(10.dp))
            Field(tags, { tags = it.take(400) }, "Tags")
            Body("Separate up to 12 tags with commas. Each tag can have 30 characters.", Modifier.padding(vertical = 8.dp))
            val valid = tags.split(',').count { it.isNotBlank() } <= 12 && tags.split(',').none { it.trim().length > 30 }
            if (!valid) Body("Shorten the list or the individual tags before saving.")
            Primary(if (tags.tagList() == mark.tags) "Done" else "Save tags", {
                if (tags.tagList() != mark.tags) edit(LibraryEdit.Tags(url, tags.tagList()))
                close()
            }, Modifier.fillMaxWidth(), valid)
        }
    }
}

private enum class LibrarySheet { CREATE, RENAME, REMOVE, MEMBERS }
private enum class LibraryTool { SEARCH, ASK, BRIEF, QUEUE, NOTEBOOK }

@Composable
internal fun LibraryPage(state: State, act: (Action) -> Unit, openAccount: () -> Unit, sections: @Composable () -> Unit, close: () -> Unit) {
    val library = state.library
    var id by rememberSaveable { mutableStateOf<Long?>(null) }
    val shelf = library.shelves.firstOrNull { it.id == id }
    var bookmarkOnly by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var tool by rememberSaveable { mutableStateOf<LibraryTool?>(null) }
    var sheet by rememberSaveable { mutableStateOf<LibrarySheet?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val scoped = shelf != null || bookmarkOnly || tag != null
    val list = rememberLazyListState()
    val detail = key(id, bookmarkOnly, tag) { rememberLazyListState() }
    val stories = remember(state.history, library, shelf, bookmarkOnly, tag) {
        state.history.filter {
            val mark = library[it.seed.url]
            (shelf == null || shelf.id in mark.shelves) && (!bookmarkOnly || mark.bookmarked) &&
                (tag == null || mark.tags.any { t -> t.folded() == tag?.folded() })
        }
    }
    fun edit(change: LibraryEdit) = act(Action.Organize(change))
    fun back() {
        when {
            tool != null -> {
                if (tool == LibraryTool.ASK) act(Action.CloseCollectionAsk)
                tool = null
            }
            scoped -> { id = null; tag = null; bookmarkOnly = false }
            else -> close()
        }
    }
    BackHandler { back() }
    val title = shelf?.name ?: tag?.let { "#$it" } ?: if (bookmarkOnly) "Bookmarks" else "Library"
    when (tool) {
        LibraryTool.QUEUE -> { ReadingQueue(state, act, ::back); return }
        LibraryTool.NOTEBOOK -> { NotebookPage(state, act, ::back); return }
        LibraryTool.SEARCH -> { LibrarySearchPage(state, shelf?.id, act, ::back); return }
        LibraryTool.ASK -> { CollectionAskPage(title, stories, state, act, openAccount, ::back); return }
        LibraryTool.BRIEF -> { BriefPage(title, stories, act, ::back); return }
        null -> Unit
    }
    val others = if (shelf == null) emptyList() else state.history.filterNot { shelf.id in library[it.seed.url].shelves }
    val related by produceState(emptyList<RelatedStory>(), stories, others, library) {
        value = if (others.isEmpty() || stories.isEmpty()) emptyList()
            else withContext(Dispatchers.Default) { relatedStories(stories, others, library) }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            WorkspaceFrame(if (scoped) "Library" else title, if (scoped) "Back to library" else null, ::back) {
                LazyColumn(state = if (scoped) detail else list, contentPadding = PaddingValues(20.dp)) {
                    item {
                        ReaderError(state.error)
                        if (scoped) {
                            Eyebrow(if (shelf != null) "Collection" else "Saved articles")
                            Headline(title, Modifier.padding(top = 6.dp), 30)
                            Body("${stories.size} saved " + if (stories.size == 1) "story" else "stories")
                            if (shelf != null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Link("Manage articles", { sheet = LibrarySheet.MEMBERS })
                                    Link("Rename", { sheet = LibrarySheet.RENAME })
                                    Link("Delete collection", { sheet = LibrarySheet.REMOVE })
                                }
                                if (stories.isNotEmpty()) {
                                    Rule(strong = true)
                                    ActionRow("Ask across stories", { tool = LibraryTool.ASK }, "Review excerpts before sending")
                                    ActionRow("Research brief", { tool = LibraryTool.BRIEF }, "Preview, export or share")
                                    Link("Search this collection", { tool = LibraryTool.SEARCH })
                                }
                            }
                        } else {
                            ActionRow("Search saved articles", { tool = LibraryTool.SEARCH }, "Claims, reports, documents and earlier versions")
                            FollowedTopics(state, act)
                            ActionRow("Reading queue", { tool = LibraryTool.QUEUE }, "${library.queue.size} queued")
                            ActionRow("Notebook", { tool = LibraryTool.NOTEBOOK }, "${library.highlights.size} highlights")
                            ActionRow("Bookmarks", { bookmarkOnly = true }, "${library.marks.values.count { it.bookmarked }} saved")
                            Spacer(Modifier.height(20.dp))
                            SectionTitle("Collections")
                            Link("New collection", { sheet = LibrarySheet.CREATE })
                            if (library.shelves.isEmpty()) Body("Group stories to compare their evidence or share a brief.")
                        }
                    }
                    if (!scoped) {
                        items(library.shelves, key = { it.id }) { collection ->
                            val count = library.stories(collection.id, state.history).size
                            ActionRow(collection.name, { id = collection.id }, if (count == 1) "1 story" else "$count stories")
                        }
                        item {
                            val tags = library.marks.values.flatMap { it.tags }.distinctBy { it.folded() }.sortedBy { it.folded() }
                            if (tags.isNotEmpty()) {
                                SectionTitle("Tags", Modifier.padding(top = 20.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    tags.forEach { value -> Link("#$value", { tag = value }) }
                                }
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(22.dp))
                        Rule(strong = true)
                        SectionTitle(if (scoped) "Articles" else "All saved articles", Modifier.padding(vertical = 12.dp))
                        if (stories.isEmpty()) Body(when {
                            shelf != null && state.history.isNotEmpty() -> "Use Manage articles to add a story."
                            bookmarkOnly -> "Open an article, tap Save and choose Bookmarks."
                            else -> "Open a story on Home to save it here."
                        })
                    }
                    items(stories, key = { it.seed.url }) { story ->
                        val mark = library[story.seed.url]
                        HistoryRow(story, { act(Action.Open(story)) }, { editing = story.seed.url }, mark)
                    }
                    if (shelf != null && related.isNotEmpty()) {
                        item {
                            SectionTitle("Related stories", Modifier.padding(top = 24.dp, bottom = 8.dp))
                            Body("Suggested from shared words and tags on this device.")
                        }
                        items(related) { suggestion ->
                            val story = suggestion.story
                            ActionRow(story.seed.title, { act(Action.Open(story)) }, "Shared · " + suggestion.terms.take(3).joinToString())
                            Link("Add to ${shelf.name}", { edit(LibraryEdit.Include(shelf.id, story.seed.url, true)) })
                        }
                    }
                }
            }
        }
        if (!scoped) sections()
    }
    state.history.firstOrNull { it.seed.url == editing }?.let { story ->
        OrganizeSheet(story, library, act) { editing = null }
    }
    val dismiss = { sheet = null }
    when (sheet) {
        LibrarySheet.CREATE, LibrarySheet.RENAME -> {
            val rename = shelf?.takeIf { sheet == LibrarySheet.RENAME }
            ParallaxSheet("Library", if (rename == null) "New collection" else "Rename collection", dismiss) {
                NameEditor(library, rename) {
                    edit(if (rename == null) LibraryEdit.Create(it) else LibraryEdit.Rename(rename.id, it))
                    dismiss()
                }
            }
        }
        LibrarySheet.MEMBERS -> if (shelf != null) ParallaxSheet(shelf.name, "Manage articles", dismiss) {
            if (state.history.isEmpty()) Body("Open a story on Home first.")
            for (story in state.history) {
                val included = shelf.id in library[story.seed.url].shelves
                ActionRow(story.seed.title.ifBlank { story.seed.publisher }, {
                    edit(LibraryEdit.Include(shelf.id, story.seed.url, !included))
                }, if (included) "In collection · Tap to remove" else "Add to collection")
            }
            Primary("Done", dismiss, Modifier.fillMaxWidth())
        }
        LibrarySheet.REMOVE -> if (shelf != null) ParallaxSheet("Library", "Delete ${shelf.name}?", dismiss) {
            Body("Saved searches for this collection will also be deleted. The articles stay in your library, where recent history limits still apply.")
            Primary("Delete collection", { edit(LibraryEdit.Remove(shelf.id)); dismiss(); id = null },
                Modifier.fillMaxWidth().padding(top = 14.dp))
            Link("Cancel", dismiss)
        }
        null -> Unit
    }
}
