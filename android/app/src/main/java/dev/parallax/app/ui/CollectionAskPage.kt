package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State

@Composable
internal fun CollectionAskPage(
    name: String, stories: List<Story>, state: State, act: (Action) -> Unit,
    openAccount: () -> Unit, close: () -> Unit,
) {
    var question by rememberSaveable(name) { mutableStateOf("") }
    var reviewing by remember(name, stories) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val busy = state.progress.isNotBlank()
    val answer = state.collectionAnswer?.takeIf { it.stories == stories && !busy }
    var inspecting by remember(name, stories, answer) { mutableStateOf<CollectionPassage?>(null) }
    BackHandler(reviewing) { reviewing = false }
    WorkspaceFrame(
        if (reviewing) "Review passages" else "Ask across stories",
        if (reviewing) "Back to question" else "Back to collection",
        { if (reviewing) reviewing = false else close() },
    ) {
        ReaderProgress(state.progress, act)
        if (reviewing) {
            ReviewPassages(name, stories, question.trim(), state, act, openAccount, edit = { reviewing = false })
            return@WorkspaceFrame
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) content@{
            ReaderError(state.error)
            SectionTitle(name)
            if (stories.isEmpty()) {
                Body("Add stories to this collection before asking a question.", Modifier.padding(top = 8.dp))
                return@content
            }
            Body("Search ${storyCount(stories.size)} on this device, including saved reports and documents. " +
                "Review the selected excerpts before sending anything.", Modifier.padding(vertical = 12.dp))
            Field(question, { question = it.take(2000) }, "Your question")
            Spacer(Modifier.height(12.dp))
            Primary("Review passages", { focus.clearFocus(); reviewing = true }, Modifier.fillMaxWidth(),
                enabled = !busy && question.isNotBlank())
            if (answer != null) {
                Spacer(Modifier.height(24.dp))
                Rule(strong = true)
                SectionTitle(answer.question, Modifier.padding(vertical = 12.dp))
                val citations = answer.citations
                Body(when {
                    citations.isEmpty() -> "The reviewed excerpts don’t provide enough evidence to answer this question. " +
                        "Try naming a specific claim or adding another source."
                    citations.distinctBy { it.storyIndex }.size == 1 -> "These passages come from one story. Tap a passage to read it in context."
                    else -> "Tap a passage to see the source and read it in context."
                }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                citations.forEachIndexed { index, passage ->
                    CollectionExcerpt(index, passage) { inspecting = passage }
                }
            } else if (!busy) {
                SectionTitle("Try a question", Modifier.padding(top = 24.dp))
                for (prompt in listOf("Where do publishers disagree?", "What changed in the last three months?",
                    "What evidence supports the forecasts?")) {
                    ActionRow(prompt, { question = prompt })
                }
            }
        }
    }
    inspecting?.let { CitationSheet(it, act) { inspecting = null } }
}

private fun storyCount(size: Int) = if (size == 1) "1 story" else "$size stories"

@Composable
private fun ReviewPassages(
    name: String, stories: List<Story>, question: String, state: State, act: (Action) -> Unit,
    openAccount: () -> Unit, edit: () -> Unit,
) {
    var review by remember(stories, question) { mutableStateOf<CollectionReview?>(null) }
    LaunchedEffect(stories, question) { review = reviewCollection(stories, question) }
    val passages = review?.passages
    val model = state.catalog.resolve(state.settings.preferredModel)
    LazyColumn(contentPadding = PaddingValues(20.dp)) {
        item {
            SectionTitle(name)
            Snippet(question, Modifier.padding(vertical = 12.dp))
            when {
                passages == null -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Body("Selecting excerpts on this device…")
                }
                passages.isEmpty() -> Body("No readable passages found in the saved stories or documents.")
                else -> {
                    val included = passages.distinctBy { it.storyIndex }.size
                    val unit = if (passages.size == 1) "passage" else "passages"
                    SectionTitle("${passages.size} saved $unit · $included of ${storyCount(stories.size)}")
                    Body("ChatGPT${model?.let { " ($it)" }.orEmpty()} will receive your question, " +
                        "the selected excerpts below, source types, publishers, dates and page numbers when available. " +
                        "This may count toward your usage allowance.", Modifier.padding(vertical = 10.dp))
                    if (passages.any { it.kind == RecordKind.IMPORTED_PDF || it.article.pasted }) {
                        Body("Check imported or pasted text for private details. PDF files and filenames stay on this device.",
                            Modifier.padding(bottom = 12.dp), LocalPalette.current.ink)
                    }
                    when {
                        !state.connected -> Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
                        model == null -> {
                            Body(state.catalog.error ?: "Load your available models to continue.")
                            Secondary("Refresh models", { act(Action.RefreshModels) }, Modifier.fillMaxWidth(),
                                enabled = !state.catalog.refreshing)
                        }
                        else -> Primary("Send question", {
                            edit()
                            act(Action.AskCollection(stories, question))
                        }, Modifier.fillMaxWidth(), enabled = state.progress.isBlank())
                    }
                }
            }
            Link("Edit question", edit, Modifier.fillMaxWidth())
            Rule(strong = true)
        }
        itemsIndexed(passages.orEmpty()) { index, passage -> CollectionExcerpt(index, passage) }
    }
}

private fun CollectionPassage.origin(): String = listOfNotNull(
    when {
        kind == RecordKind.IMPORTED_PDF -> "Imported PDF · Origin unverified"
        article.pasted -> "Pasted text · Origin unverified"
        kind != null -> "Primary source · ${kind.name.lowercase()}"
        article === story.seed -> "Original article"
        else -> "Related report"
    },
    publisher,
    published?.let { "Published $it" } ?: "Publication date unknown",
    page,
).joinToString(" · ")

@Composable
private fun CollectionExcerpt(index: Int, passage: CollectionPassage, inspect: (() -> Unit)? = null) {
    val click = if (inspect == null) Modifier else Modifier.clickable(
        role = Role.Button, onClickLabel = "Read cited passage in context", onClick = inspect)
    Row(Modifier.fillMaxWidth().then(click).heightIn(min = 48.dp).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Eyebrow("[${index + 1}] · Story ${passage.storyIndex + 1} · ${passage.story.seed.title}")
            if (passage.article !== passage.story.seed) SectionTitle(passage.article.title)
            Eyebrow(passage.origin())
            Snippet(passage.text)
        }
        if (inspect != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = LocalPalette.current.detail)
    }
    Rule()
}

@Composable
private fun CitationSheet(passage: CollectionPassage, act: (Action) -> Unit, close: () -> Unit) {
    val article = passage.article
    val selected = passage.sentenceIndex
    val p = LocalPalette.current
    ParallaxSheet("Saved passage", article.title.ifBlank { "Headline unavailable" }, close) {
        SectionTitle(passage.origin())
        formatSavedAt(passage.story.savedAt)?.let { Eyebrow("Saved $it", Modifier.padding(vertical = 8.dp)) }
        for (i in selected - 1..selected + 1) {
            val text = article.sentences.getOrNull(i)?.takeIf { it.isNotBlank() } ?: continue
            if (i == selected) {
                Column(Modifier.padding(vertical = 8.dp).fillMaxWidth().background(p.wash)
                    .drawBehind { drawLine(p.blue, Offset.Zero, Offset(0f, size.height), 3.dp.toPx()) }
                    .padding(12.dp)) {
                    Eyebrow(article.pageLabel(i) ?: "Sentence ${i + 1}", Modifier.padding(bottom = 4.dp))
                    Snippet(text)
                }
            } else {
                article.pageLabel(i)?.let { Eyebrow(it) }
                Snippet(text, Modifier.padding(vertical = 8.dp))
            }
        }
        if (passage.kind != RecordKind.IMPORTED_PDF && !article.pasted && article.url.isNotBlank()) {
            ActionRow("Open publisher page", { act(Action.Browse(article.url)) }, article.url, external = true)
        }
    }
}
