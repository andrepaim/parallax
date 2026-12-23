package dev.parallax.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    RecordKind.IMPORTED_PDF -> "Imported PDF · Origin unverified"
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
    val editable = !archived && !story.demo && !story.seed.restricted
    val records = story.documents?.records.orEmpty().filter { record ->
        target == null || record.kind == RecordKind.IMPORTED_PDF || record.matches.any { it.claimIndex == target }
    }
    val atPdfLimit = records.count { it.kind == RecordKind.IMPORTED_PDF } >= maxImportedPdfs
    var confirming by rememberSaveable { mutableStateOf(false) }
    var inspected by remember(story) { mutableStateOf<Pair<PrimaryRecord, DocumentMatch>?>(null) }
    val busy = state.progress.isNotBlank()
    var reading by remember(story) { mutableStateOf<Pair<PrimaryRecord, Int?>?>(null) }
    var comparing by remember(story) { mutableStateOf<PrimaryRecord?>(null) }
    var removing by remember(story) { mutableStateOf<PrimaryRecord?>(null) }
    var pickerError by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && editable && !busy && !atPdfLimit) act(Action.ImportPdf(uri))
    }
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
                        story.seed.restricted -> Body("Primary source research needs a readable story.")
                        else -> {
                            Body("Look for the original public records, studies, filings or interviews behind this reporting.")
                            Spacer(Modifier.height(12.dp))
                            if (!busy) {
                                if (!state.connected) Primary("Connect ChatGPT", openAccount)
                                else Primary(if (claim == null) "Find primary sources" else "Find more evidence",
                                    { confirming = true }, Modifier.fillMaxWidth())
                                Spacer(Modifier.height(10.dp))
                                Secondary("Import PDF", {
                                    pickerError = false
                                    try {
                                        picker.launch(arrayOf("application/pdf"))
                                    } catch (_: ActivityNotFoundException) {
                                        pickerError = true
                                    }
                                }, Modifier.fillMaxWidth(), enabled = !atPdfLimit)
                                if (atPdfLimit) Body("Six PDFs saved. Remove one to import another.")
                                else Eyebrow("Save text locally from an unencrypted PDF up to 10 MiB and 100 pages. " +
                                    "Up to six PDFs per story, each with 32,000 characters or 500 passages. No OCR or automatic upload.",
                                    Modifier.padding(top = 8.dp))
                                if (!atPdfLimit && story.documents?.records.orEmpty().size >= 8) {
                                    Body("Eight records saved. Importing a new one can replace an older web record.")
                                }
                                if (pickerError) ReaderError("No Android document picker is available.")
                            }
                        }
                    }
                    if ((state.documentTarget == target || state.documentTarget == null) && state.documentMessage.isNotBlank()) Body(state.documentMessage,
                        Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
                    Spacer(Modifier.height(18.dp))
                    if (records.any { record -> record.matches.any { target == null || target == it.claimIndex } }) {
                        Body("Tap a passage to compare it with the claim. Check the issuer and context before relying on an AI match.")
                    } else if (claim != null) Body("No saved primary record matches this claim yet.")
                    else if (records.isEmpty()) Body("No records saved yet.")
                }
                for (record in records) {
                    val article = record.article
                    item {
                        Spacer(Modifier.height(22.dp))
                        Rule(strong = true)
                        Eyebrow(listOfNotNull(record.kind.label(), article.publicationLabel()).joinToString(" · "),
                            Modifier.padding(top = 14.dp, bottom = 6.dp))
                        Headline(article.title, size = 23)
                        if (record.kind == RecordKind.IMPORTED_PDF) {
                            article.description?.let { Body(it, Modifier.padding(vertical = 8.dp)) }
                            val preview = article.sentences.firstOrNull().orEmpty()
                            val page = article.pageLabel(0).orEmpty()
                            ActionRow("Read saved PDF text", { reading = record to null },
                                "$page · " + preview.take(170) + if (preview.length > 170) "…" else "")
                            if (editable && !busy && state.connected) {
                                ActionRow("Compare PDF with story", { comparing = record },
                                    "Review what ChatGPT will receive.")
                            }
                            if (editable && !busy) Link("Remove PDF", { removing = record })
                        } else SectionTitle(article.publisher, Modifier.padding(vertical = 8.dp))
                    }
                    for (match in record.matches.filter { target == null || it.claimIndex == target }) {
                        val sentence = article.sentences.getOrNull(match.sentenceIndex) ?: continue
                        item {
                            val label = listOfNotNull(match.label(), article.pageLabel(match.sentenceIndex)).joinToString(" · ")
                            ActionRow(label, { inspected = record to match }, "“$sentence”")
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

    reading?.let { (record, page) -> PdfReader(record, page) { reading = null } }
    comparing?.takeIf { editable && !busy && state.connected }?.let { record ->
        PdfConsent(record, story.documentClaims(null).values, state.catalog.resolve(state.settings.preferredModel),
            close = { comparing = null }, send = { comparing = null; act(Action.ComparePdf(record)) })
    }
    removing?.takeIf { editable && !busy }?.let { record ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove PDF?", fontFamily = Newsreader) },
            text = { Body("Remove saved text and matches for “${record.article.title}” from this version of the story? " +
                "The original file stays in place.", Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { removing = null; act(Action.RemovePdf(record)) }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep PDF") } }
        )
    }
    inspected?.let { (record, match) ->
        val article = record.article
        ParallaxSheet(record.kind.label(), article.title, { inspected = null }) {
            Eyebrow(story.seed.publisher)
            Snippet(story.seed.sentences[match.claimIndex], Modifier.padding(vertical = 10.dp))
            Rule()
            SectionTitle(match.label(), Modifier.padding(top = 14.dp))
            val i = match.sentenceIndex
            val page = article.pageNumbers?.getOrNull(i)
            Eyebrow(article.pageLabel(i) ?: article.publisher, Modifier.padding(vertical = 6.dp))
            fun samePage(index: Int) = page == null || article.pageNumbers?.getOrNull(index) == page
            if (samePage(i - 1)) article.sentences.getOrNull(i - 1)?.takeIf(String::isNotBlank)?.let { Body(it) }
            Snippet(article.sentences[i], Modifier.padding(vertical = 10.dp))
            if (samePage(i + 1)) article.sentences.getOrNull(i + 1)?.takeIf(String::isNotBlank)?.let { Body(it) }
            if (page != null) ActionRow("Read saved PDF text", { inspected = null; reading = record to page })
            record.originIndex?.let { index ->
                SectionTitle("Evidence of origin", Modifier.padding(top = 18.dp, bottom = 6.dp))
                Snippet(article.sentences[index])
            }
            if (!story.demo && article.url.isNotBlank()) {
                ActionRow("Open original document", { act(Action.Browse(article.url)) }, article.url, external = true)
            }
        }
    }
    if (confirming && editable && !busy && state.connected) {
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
        val scope = if (claim != null) "the selected claim" else "up to 12 sentences from the original"
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Search for primary sources?", fontFamily = Newsreader) },
            text = {
                Body("ChatGPT will receive the headline, date and $scope using $model. " +
                    "Parallax may request up to eight public pages and send their titles, domains, dates and excerpts to ChatGPT for matching. " +
                    "These requests use your plan. Your device keeps up to eight records including imported PDFs and eight unverified links for this story. New results can replace older web records.",
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { confirming = false; act(Action.FindDocuments(target)) }) { Text("Search and compare") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Not now") } }
        )
    }
}
