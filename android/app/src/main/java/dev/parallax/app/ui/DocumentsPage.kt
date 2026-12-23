package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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

private fun RecordKind.label() = when (this) {
    RecordKind.GOVERNMENT -> "Government record"
    RecordKind.COURT -> "Court decision"
    RecordKind.LEGISLATION -> "Legislation"
    RecordKind.RESEARCH -> "Original research"
    RecordKind.FINANCIAL -> "Financial filing"
    RecordKind.STATEMENT -> "Original statement"
    RecordKind.INTERVIEW -> "Interview"
}

private fun DocumentMatch.label() = when (relation) {
    Relation.AGREES -> "Supports the claim"
    Relation.QUALIFIES -> "Qualifies the claim"
    Relation.DISAGREES -> "Disputes the claim"
    Relation.UNCLEAR, Relation.NOT_FOUND -> "Unclear"
}

@Composable
internal fun DocumentsPage(
    state: State, target: Int?, act: (Action) -> Unit, openAccount: () -> Unit, close: () -> Unit,
    archived: Boolean = false
) {
    val story = state.story ?: return
    val claim = target?.let { story.seed.sentences.getOrNull(it) }
    val records = story.documents?.records.orEmpty().filter { record ->
        target == null || record.matches.any { it.claimIndex == target }
    }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var inspected by remember(story) { mutableStateOf<Pair<PrimaryRecord, DocumentMatch>?>(null) }
    val busy = state.progress.isNotBlank()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back from primary sources") }
                Headline("Primary sources", size = 24)
            }
            Rule()
            ReaderProgress(state.progress, act)
            LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                item {
                    ReaderError(state.error)
                    if (claim != null) {
                        SectionTitle("Selected claim")
                        Snippet(claim, Modifier.padding(vertical = 10.dp))
                    }
                    when {
                        archived -> Body("Saved with this earlier version.")
                        story.demo -> Body("Fictional example · Saved on this device")
                        else -> {
                            Body("Look for the original public records, studies, filings or interviews behind this reporting.")
                            Spacer(Modifier.height(12.dp))
                            if (!busy) {
                                if (!state.connected) Primary("Connect ChatGPT", openAccount)
                                else Primary(if (claim == null) "Find primary sources" else "Find more evidence",
                                    { confirming = true }, Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (state.documentTarget == target && state.documentMessage.isNotBlank()) Body(state.documentMessage,
                        Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
                    Spacer(Modifier.height(18.dp))
                    if (records.isNotEmpty()) {
                        Body("Tap a passage to compare it with the claim. Check the issuer and context before relying on an AI match.")
                    } else if (claim != null) Body("No saved primary record matches this claim yet.")
                    else Body("No matched records saved yet. Only readable web pages can be assessed.")
                }
                for (record in records) {
                    val article = record.article
                    item {
                        Spacer(Modifier.height(22.dp))
                        Rule(strong = true)
                        Eyebrow(listOfNotNull(record.kind.label(), article.publicationLabel()).joinToString(" · "),
                            Modifier.padding(top = 14.dp, bottom = 6.dp))
                        Headline(article.title, size = 23)
                        SectionTitle(article.publisher, Modifier.padding(vertical = 8.dp))
                    }
                    for (match in record.matches.filter { target == null || it.claimIndex == target }) {
                        val sentence = article.sentences.getOrNull(match.sentenceIndex) ?: continue
                        item {
                            ActionRow(match.label(), { inspected = record to match }, "“$sentence”")
                        }
                    }
                    if (!story.demo && article.url.isNotBlank()) item {
                        ActionRow("Open record", { act(Action.Browse(article.url)) }, article.url, external = true)
                    }
                }
                val leads = story.documents?.leads.orEmpty()
                if (leads.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(24.dp))
                        SectionTitle("Unverified links")
                        Body("These links from searches for this story are excluded from assessments and answers.",
                            Modifier.padding(vertical = 8.dp))
                    }
                    for (lead in leads) item {
                        ActionRow(lead.url, { act(Action.Browse(lead.url)) }, lead.reason, external = true)
                    }
                }
            }
        }
    }

    inspected?.let { (record, match) ->
        val article = record.article
        ParallaxSheet(record.kind.label(), article.title, { inspected = null }) {
            Eyebrow(story.seed.publisher)
            Snippet(story.seed.sentences[match.claimIndex], Modifier.padding(vertical = 10.dp))
            Rule()
            SectionTitle(match.label(), Modifier.padding(top = 14.dp))
            Eyebrow(article.publisher, Modifier.padding(vertical = 6.dp))
            val i = match.sentenceIndex
            article.sentences.getOrNull(i - 1)?.takeIf(String::isNotBlank)?.let { Body(it) }
            Snippet(article.sentences[i], Modifier.padding(vertical = 10.dp))
            article.sentences.getOrNull(i + 1)?.takeIf(String::isNotBlank)?.let { Body(it) }
            record.originIndex?.let { index ->
                SectionTitle("Evidence of origin", Modifier.padding(top = 18.dp, bottom = 6.dp))
                Snippet(article.sentences[index])
            }
            if (!story.demo && article.url.isNotBlank()) {
                ActionRow("Open original document", { act(Action.Browse(article.url)) }, article.url, external = true)
            }
        }
    }
    if (confirming && !busy && state.connected) {
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
        val scope = if (claim != null) "the selected claim" else "up to 12 sentences from the original"
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Search for primary sources?", fontFamily = Newsreader) },
            text = {
                Body("ChatGPT will receive the headline, date and $scope using $model. " +
                    "Parallax may request up to eight public pages and send their titles, domains, dates and excerpts to ChatGPT for matching. " +
                    "These requests use your plan. Your device keeps up to eight matched records and eight unverified links for this story. New results can replace older ones.",
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { confirming = false; act(Action.FindDocuments(target)) }) { Text("Search and compare") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Not now") } }
        )
    }
}
