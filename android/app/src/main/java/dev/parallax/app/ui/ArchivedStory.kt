package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*

/** Read-only. All indices, including those in Perspectives, belong to this copy. */
@Composable
internal fun ArchivedStory(story: Story, act: (Action) -> Unit, close: () -> Unit) {
    var documents by rememberSaveable { mutableStateOf(false) }
    var matrix by rememberSaveable { mutableStateOf(false) }
    var perspectives by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    if (documents) {
        BackHandler { documents = false }
        DocumentsPage(dev.parallax.app.State(story = story), null, act, {}, { documents = false }, archived = true)
        return
    }
    if (matrix) {
        BackHandler { matrix = false }
        CoverageMatrix(story, act) { matrix = false }
        return
    }
    if (perspectives) BackHandler { perspectives = false }
    val saved = formatSavedAt(story.savedAt) ?: "Save date unknown"
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.heightIn(min = 60.dp).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (perspectives) perspectives = false else close() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, if (perspectives) "Back to saved version" else "Back to revisions")
                }
                Headline(if (perspectives) "Saved perspectives" else "Saved version", size = 24)
            }
            Rule()
            if (perspectives) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    Eyebrow(saved)
                    Body("These findings refer to this earlier copy.", Modifier.padding(vertical = 12.dp))
                    PerspectiveContent(story, act)
                }
            } else {
                LazyColumn(state = list, contentPadding = PaddingValues(20.dp)) {
                    item {
                        Eyebrow(saved)
                        Headline(story.seed.title.ifBlank { story.seed.publisher }, Modifier.padding(vertical = 12.dp), 26)
                        if (story.seed.pasted) Body("Pasted copy · Text unverified")
                        if (story.seed.restricted) Body("The original text was unavailable.")
                        if (story.documents != null) ActionRow("Saved primary sources", { documents = true })
                        if (story.perspectives != null) ActionRow("Saved perspectives", { perspectives = true })
                        if (remember(story) { story.coverageRows().isNotEmpty() }) {
                            ActionRow("Coverage matrix", { matrix = true })
                        }
                        if (story.summary.isNotBlank()) Body(story.summary, Modifier.padding(vertical = 12.dp))
                    }
                    for (article in listOf(story.seed) + story.sources) {
                        if (article.restricted) continue
                        item {
                            SectionTitle(article.publisher, Modifier.padding(top = 18.dp))
                            if (article !== story.seed) Headline(article.title, Modifier.padding(top = 8.dp), 21)
                        }
                        items(article.sentences) { text ->
                            if (text.isNotBlank()) Snippet(text, Modifier.padding(top = 12.dp))
                        }
                        if (!story.demo && article.url.isNotBlank()) item {
                            ActionRow("Open current page", { act(Action.Browse(article.url)) }, external = true)
                        }
                    }
                }
            }
        }
    }
}
