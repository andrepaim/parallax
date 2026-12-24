package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.LibraryEdit
import dev.parallax.app.State
import dev.parallax.app.Story

@Composable
internal fun QueueLink(story: Story, queued: Boolean, act: (Action) -> Unit) {
    Link(if (queued) "Remove from queue" else "Add to reading queue", {
        act(Action.Organize(LibraryEdit.Queue(story.seed.url, !queued)))
    })
}

@Composable
internal fun ReadingQueue(state: State, act: (Action) -> Unit, close: () -> Unit) {
    val byUrl = state.history.associateBy { it.seed.url }
    val order = state.library.queue
    val queued = order.mapNotNull(byUrl::get)
    var adding by rememberSaveable { mutableStateOf(false) }
    WorkspaceFrame("Reading queue", "Back from queue", close) {
        LazyColumn(contentPadding = PaddingValues(20.dp)) {
            item {
                ReaderError(state.error)
                Body("Queued stories stay available offline. Removing one from the queue leaves it in your library.")
                if (state.history.isNotEmpty()) Link(if (adding) "Done adding" else "Add articles", { adding = !adding })
                else Body("Open an article on Home first.", Modifier.padding(top = 12.dp))
                Rule(strong = true)
            }
            if (adding) {
                items(state.history, key = { it.seed.url }) { story ->
                    val url = story.seed.url
                    val added = url in order
                    ActionRow(story.seed.title.ifBlank { story.seed.publisher },
                        { act(Action.Organize(LibraryEdit.Queue(url, !added))) },
                        if (added) "Queued · Tap to remove" else "Add to queue")
                }
            } else {
                itemsIndexed(queued, key = { _, story -> story.seed.url }) { index, story ->
                    val url = story.seed.url
                    val percent = state.library[url].percent
                    val label = if (index == 0) "Up next" else "#${index + 1}"
                    Column(Modifier.padding(vertical = 12.dp)) {
                        Eyebrow("$label · ${story.seed.publisher}" + if (percent > 0) " · $percent% read" else "")
                        TextButton(onClick = { act(Action.Open(story)) }, contentPadding = PaddingValues(0.dp)) {
                            Snippet(story.seed.title.ifBlank { "Restricted article" }, Modifier.fillMaxWidth())
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            if (index != 0) Link("Read next", { act(Action.Organize(LibraryEdit.ReadNext(url))) })
                            QueueLink(story, true, act)
                        }
                    }
                    Rule()
                }
                if (queued.isEmpty() && state.history.isNotEmpty()) item {
                    Body("Your queue is empty. Choose Add articles to plan your next read.", Modifier.padding(top = 16.dp))
                }
            }
        }
    }
}
