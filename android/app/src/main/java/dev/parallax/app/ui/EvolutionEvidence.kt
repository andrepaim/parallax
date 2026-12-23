package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.parallax.app.*

internal fun List<Story>.label(story: Story) =
    "Version ${indexOf(story) + 1} · ${formatSavedAt(story.savedAt) ?: "Save date unknown"}"

private fun SavedPassage.sourceLabel(): String {
    val publisher = article.publisher.ifBlank { "Unknown publisher" }
    return when {
        article.pasted -> "$publisher · Pasted copy"
        article.restricted -> "$publisher · Restricted"
        ref.articleIndex == -1 -> "$publisher · Original"
        else -> publisher
    }
}

private fun published(date: String?) = date?.let { "Published $it" } ?: "Publication date unknown"

internal fun LazyListScope.timeline(data: Evolution, versions: List<Story>, inspect: (SavedPassage) -> Unit) {
    item {
        SectionTitle("Reports by publication date")
        Body(if (data.timeline.isEmpty()) "No report text or headline was saved."
            else "First seen is when Parallax first saved the report in this history. Tap a report to read the saved text.",
            Modifier.padding(vertical = 8.dp))
        Rule(strong = true)
    }
    items(data.timeline) { report ->
        val passage = report.evidence
        val p = LocalPalette.current
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Read saved report") { inspect(passage) }
            .drawBehind {
                val x = 6.dp.toPx()
                drawLine(p.line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                drawCircle(if (report.published != null) p.blue else p.detail, 4.dp.toPx(), Offset(x, 23.dp.toPx()))
            }.padding(start = 22.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(published(report.published), color = p.blue, style = MaterialTheme.typography.labelLarge)
                Eyebrow(passage.sourceLabel())
                Snippet(passage.article.title.ifBlank { "Headline unavailable" })
                Eyebrow("First seen · ${formatSavedAt(report.firstSeen) ?: "Unknown"}")
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.detail)
        }
        Rule()
    }
    item {
        SectionTitle("Later developments", Modifier.padding(top = 20.dp, bottom = 6.dp))
        Body(if (data.developments.isEmpty()) "No later developments in the saved copies yet."
            else "Highlights in the order they appeared in saved versions. See Revisions for exact edits.",
            Modifier.padding(bottom = 12.dp))
    }
    changes(data.developments, versions, inspect)
}

private fun ChangeKind.title() = when (this) {
    ChangeKind.REPORT -> "Newly seen report"
    ChangeKind.PASSAGE -> "New passage"
    ChangeKind.FIGURE -> "Changed figure"
    ChangeKind.DISAGREEMENT -> "New disagreement"
    ChangeKind.PERSPECTIVE -> "New perspective"
    ChangeKind.CORRECTION -> "Correction notice"
    ChangeKind.HEADLINE -> "Changed headline"
    ChangeKind.REMOVED -> "Passage missing from the later copy"
}

internal fun LazyListScope.changes(changes: List<Change>, versions: List<Story>, inspect: (SavedPassage) -> Unit) {
    items(changes) { change ->
        Rule(strong = true)
        SectionTitle(change.kind.title(), Modifier.padding(top = 12.dp))
        change.explanation?.let { Body(it, Modifier.padding(top = 6.dp)) }
        change.evidence.forEach { passage ->
            PassageRow(passage, versions.label(passage.story), inspect)
        }
    }
}

@Composable
internal fun PassageRow(passage: SavedPassage, label: String, inspect: (SavedPassage) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Read saved report") { inspect(passage) }
        .heightIn(min = 48.dp).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Eyebrow(label)
            Text(passage.sourceLabel(), color = p.blue, style = MaterialTheme.typography.labelLarge)
            Snippet(passage.text.ifBlank { "Headline unavailable" })
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.detail)
    }
}

internal fun LazyListScope.revisions(
    data: Evolution, versions: List<Story>, inspect: (SavedPassage) -> Unit,
    expanded: List<Int>, toggle: (Int) -> Unit, open: (Story) -> Unit
) {
    item {
        SectionTitle("Saved versions")
        Body("Open an earlier copy to read its article and any saved comparisons or Perspectives offline.",
            Modifier.padding(vertical = 8.dp))
        Eyebrow("Current · ${versions.label(versions.last())}", Modifier.padding(bottom = 12.dp))
        Rule()
    }
    items(versions.dropLast(1).asReversed()) { story ->
        ActionRow("Read version ${versions.indexOf(story) + 1}", { open(story) },
            detail = "${formatSavedAt(story.savedAt) ?: "Save date unknown"} · ${story.seed.title}")
    }
    item {
        SectionTitle("Edits at the same address", Modifier.padding(top = 20.dp, bottom = 6.dp))
        Body(if (data.revisions.isEmpty()) "No two readable copies at the same address show text edits yet."
            else "These are differences in the extracted text. Extraction can change, so missing text may still be on the publisher’s page.",
            Modifier.padding(bottom = 12.dp))
    }
    for ((index, revision) in data.revisions.withIndex()) {
        val before = versions.label(revision.before.story)
        val after = versions.label(revision.after.story)
        val count = revision.removed.size + revision.added.size
        val collapsed = count > 6 && index !in expanded
        item {
            Rule(strong = true)
            Headline(revision.after.sourceLabel(), Modifier.padding(top = 16.dp), size = 22)
            if (revision.after.article.url.isNotBlank()) Eyebrow(revision.after.article.url)
            PassageRow(revision.before, "Earlier headline · $before", inspect)
            PassageRow(revision.after, "Later headline · $after", inspect)
            if (count > 6) {
                Link(if (collapsed) "Show $count changed passages" else "Hide changed passages",
                    { toggle(index) })
            }
        }
        if (collapsed) continue
        items(revision.removed) { passage ->
            Rule()
            PassageRow(passage, "Removed · $before", inspect)
        }
        items(revision.added) { passage ->
            Rule()
            PassageRow(passage, "Added · $after", inspect)
        }
    }
}

@Composable
internal fun SavedReport(passage: SavedPassage, version: String, act: (Action) -> Unit, close: () -> Unit) {
    val report = passage.article
    val p = LocalPalette.current
    val selected = passage.ref.sentenceIndex
    var wholeReport by remember(passage) { mutableStateOf(selected < 0 || report.sentences.size <= 12) }
    ParallaxSheet("Saved report", report.title.ifBlank { "Headline unavailable" }, close) {
        SectionTitle(passage.sourceLabel())
        Eyebrow(published(report.publicationLabel(passage.story.savedAt)), Modifier.padding(top = 6.dp))
        Eyebrow(version, Modifier.padding(bottom = 12.dp))
        if (!passage.story.demo && report.url.isNotBlank()) {
            ActionRow("Open publisher page", { act(Action.Browse(report.url)) }, detail = report.url, external = true)
        }
        if (report.restricted || report.sentences.none { it.isNotBlank() }) {
            Body("No article text was available.")
            return@ParallaxSheet
        }
        // Bring late citations into view without making readers scroll from the start.
        if (!wholeReport) Eyebrow("Excerpt in context", Modifier.padding(top = 12.dp))
        report.sentences.forEachIndexed { index, text ->
            if (text.isBlank() || (!wholeReport && index !in selected - 1..selected + 1)) return@forEachIndexed
            if (index == selected) {
                Column(Modifier.padding(vertical = 8.dp).fillMaxWidth().background(p.wash)
                    .drawBehind { drawLine(p.blue, Offset.Zero, Offset(0f, size.height), 3.dp.toPx()) }
                    .padding(12.dp)) {
                    Eyebrow("Sentence ${index + 1}", Modifier.padding(bottom = 4.dp))
                    Snippet(text)
                }
            } else Snippet(text, Modifier.padding(vertical = 8.dp))
        }
        if (!wholeReport) Secondary("Read full saved report", { wholeReport = true }, Modifier.fillMaxWidth())
    }
}
