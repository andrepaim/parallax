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
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.perspectiveArticles

@Composable
internal fun PerspectivesPage(state: State, act: (Action) -> Unit, openAccount: () -> Unit, close: () -> Unit) {
    val story = state.story ?: return
    val count = remember(story) { story.perspectiveArticles().size }
    val saved = story.perspectives != null
    var confirming by rememberSaveable(story) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Compare") }
                Headline("Perspectives", size = 24)
            }
            Rule()
            ReaderProgress(state.progress, act)
            Column(Modifier.fillMaxSize().verticalScroll(scroll)
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 28.dp)) {
                ReaderError(state.error)
                if (story.seed.restricted) Body("Only accessible reports are included. The original was unavailable.")
                when {
                    story.demo -> Body("Fictional example · Explore all five views offline.")
                    saved -> Body("Saved analysis · AI can misread an article. Check each interpretation against the passage.")
                    else -> Body("Read the headlines here. Use ChatGPT to compare emphasis, voices and wording across $count reports.")
                }
                if (!story.demo && state.progress.isEmpty()) {
                    if (saved && state.connected) {
                        Link("Analyze again", { confirming = true })
                    } else if (!saved) {
                        Spacer(Modifier.height(12.dp))
                        if (state.connected) Primary("Analyze perspectives", { confirming = true }, Modifier.fillMaxWidth())
                        else Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(12.dp))
                PerspectiveContent(story, act)
            }
        }
    }
    if (confirming && state.connected && state.progress.isEmpty()) {
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Analyze perspectives?", fontFamily = Newsreader) },
            text = {
                Body("Parallax will send the saved headlines and extracts from $count reports to ChatGPT using $model. " +
                    "This extra request counts toward your plan. Each extract is limited to 80 sentences and 10,000 characters. Headlines are limited to 500 characters. " +
                    (if (saved) "A new analysis will replace the saved one." else "The analysis will be saved on this device."),
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    act(Action.AnalyzePerspectives)
                }) { Text("Send and analyze") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Not now") } }
        )
    }
}
