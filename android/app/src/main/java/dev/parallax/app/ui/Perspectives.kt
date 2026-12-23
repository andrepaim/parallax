package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*

private enum class PerspectiveView(val label: String) {
    SUMMARY("Summary"), HEADLINES("Headlines"), FRAMING("Framing"), VOICES("Voices"), LANGUAGE("Language")
}

private data class Report(val index: Int, val article: Article, val label: String)
private data class Selection(val title: String, val ref: PassageRef, val highlight: String? = null)

private fun PassageRef.location() = if (sentenceIndex == -1) "Headline" else "Sentence ${sentenceIndex + 1}"
private fun Angle.label() = name.lowercase().replaceFirstChar { it.uppercase() }
private fun VoiceMode.label() = when (this) {
    VoiceMode.QUOTE -> "Direct quote"
    VoiceMode.PARAPHRASE -> "Paraphrase"
    VoiceMode.MENTION -> "Mention"
}
private fun Wording.label() = when (this) {
    Wording.ASSERTION -> "Assertion"
    Wording.ESTIMATE -> "Qualified estimate"
    Wording.ATTRIBUTION -> "Attributed statement"
    Wording.EVALUATION -> "Evaluation"
    Wording.SPECULATION -> "Speculation"
}

@Composable
internal fun PerspectiveContent(story: Story, act: (Action) -> Unit) {
    val reports = remember(story) {
        story.perspectiveArticles().mapIndexed { position, (index, article) ->
            Report(index, article, "${position + 1}. ${article.publisher.ifBlank { "Report" }}")
        }
    }
    if (reports.isEmpty()) return
    val findings = story.perspectives
    var view by rememberSaveable { mutableStateOf(PerspectiveView.SUMMARY) }
    var anchor by rememberSaveable { mutableIntStateOf(0) }
    var selection by remember(story) { mutableStateOf<Selection?>(null) }
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    val inspect: (Selection) -> Unit = { selection = it }
    val open: (Article) -> Unit = {
        if (story.demo) sample = it else act(Action.Browse(it.url))
    }

    if (findings == null) {
        SectionTitle("Headlines")
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PerspectiveView.entries.forEach { option ->
                Choice(option.label, view == option, { view = option })
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    if (findings == null) {
        Headlines(reports, null, story.demo, inspect, open)
    } else when (view) {
        PerspectiveView.SUMMARY -> Summary(remember(story) { story.perspectiveSummary() }, reports, inspect)
        PerspectiveView.FRAMING, PerspectiveView.VOICES -> {
            val rows = remember(view, findings) {
                if (view == PerspectiveView.FRAMING) framingRows(findings) else voiceRows(findings)
            }
            if (rows.isEmpty()) {
                Body("No voices were identified in the reviewed text.")
            } else {
                if (view == PerspectiveView.VOICES) {
                    Body("Rows group matching names. A direct quote uses the speaker’s words. A paraphrase restates their view. A mention simply names them.",
                        Modifier.padding(bottom = 8.dp))
                }
                Body("Tap a finding to read the passage. “No finding” means there’s no saved example here. The full report may include one.")
                PerspectiveMatrix(rows, reports, anchor, { anchor = it }, inspect)
            }
        }
        PerspectiveView.LANGUAGE -> Language(story, reports, findings.language, inspect)
        PerspectiveView.HEADLINES -> Headlines(reports, findings, story.demo, inspect, open)
    }

    val preview = sample
    if (preview != null) {
        SourceSheet(preview) { sample = null }
    } else selection?.let { selected ->
        val report = reports.firstOrNull { it.index == selected.ref.articleIndex } ?: return@let
        PassageSheet(story, report, selected, open) { selection = null }
    }
}

@Composable
private fun Summary(insights: List<PerspectiveInsight>, reports: List<Report>, inspect: (Selection) -> Unit) {
    if (insights.isEmpty()) {
        Body("There’s too little evidence in these extracts for a summary.")
        return
    }
    Body("Tap a source to check the supporting text.")
    insights.forEach { insight ->
        Spacer(Modifier.height(16.dp))
        Headline(insight.title, size = 22)
        Body(insight.text, Modifier.padding(top = 6.dp), color = LocalPalette.current.ink)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for (ref in insight.references) {
                val report = reports.firstOrNull { it.index == ref.articleIndex } ?: continue
                Link("${report.label} · ${ref.location()}", { inspect(Selection(insight.title, ref)) })
            }
        }
        Rule()
    }
}

@Composable
private fun Headlines(
    reports: List<Report>, findings: Perspectives?, demo: Boolean, inspect: (Selection) -> Unit, open: (Article) -> Unit
) {
    if (!findings?.headlines.isNullOrEmpty()) {
        Body("The highlighted words suggest what each headline emphasizes. Tap a highlighted headline to inspect it.")
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val capacity = (maxWidth / (144.dp * LocalDensity.current.fontScale)).toInt().coerceIn(1, reports.size)
        Column {
            for (group in reports.chunked(capacity)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    for (report in group) {
                        val focus = findings?.headlines?.firstOrNull { it.articleIndex == report.index }
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                            ReportHeadline(report, focus, findings != null, inspect)
                            OriginalLink(report.article, demo, open)
                        }
                    }
                    repeat(capacity - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ReportHeadline(report: Report, focus: HeadlineFocus?, analyzed: Boolean, inspect: (Selection) -> Unit) {
    val action = if (focus == null) Modifier else Modifier.clickable(role = Role.Button,
        onClickLabel = "Inspect emphasis on ${focus.phrase}") {
        inspect(Selection("${focus.angle.label()} emphasis", PassageRef(report.index, -1), focus.phrase))
    }
    Column(Modifier.fillMaxWidth().then(action).padding(top = 16.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Eyebrow(report.label)
        if (report.article.title.isBlank()) Body("Headline unavailable.")
        else {
            PassageText(report.article.title, focus?.phrase, size = 21)
            if (focus != null) SectionTitle("${focus.angle.label()} emphasis")
            else if (analyzed) Body("No emphasis identified.")
        }
    }
}

@Composable
private fun OriginalLink(article: Article, demo: Boolean, open: (Article) -> Unit) {
    when {
        demo -> ActionRow("Read sample report", { open(article) })
        article.url.isNotBlank() -> ActionRow("Open original", { open(article) }, external = true)
        else -> Rule()
    }
}

private data class MatrixCell(val label: String, val selection: Selection)
private data class MatrixRow(val title: String, val cells: Map<Int, MatrixCell>)

private fun framingRows(findings: Perspectives): List<MatrixRow> {
    val frames = findings.frames.groupBy { it.angle }
    val standard = listOf(Angle.ECONOMIC, Angle.SOCIAL, Angle.POLITICAL, Angle.ENVIRONMENTAL, Angle.LEGAL)
    return (standard + frames.keys).distinct().map { angle ->
        MatrixRow(angle.label(), frames[angle].orEmpty().associate {
            it.ref.articleIndex to MatrixCell(it.ref.location(), Selection("${angle.label()} framing", it.ref))
        })
    }
}

private fun voiceRows(findings: Perspectives) = findings.voices.groupBy { it.name.lowercase() }.values.map { voices ->
    MatrixRow(voices.first().name, voices.associate { (name, mode, ref) ->
        ref.articleIndex to MatrixCell(mode.label(), Selection("$name · ${mode.label()}", ref, name))
    })
}

@Composable
private fun PerspectiveMatrix(
    rows: List<MatrixRow>, reports: List<Report>, anchor: Int, page: (Int) -> Unit, inspect: (Selection) -> Unit
) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        val count = reports.size
        val capacity = (maxWidth / (136.dp * LocalDensity.current.fontScale)).toInt().coerceIn(1, count)
        val first = anchor.coerceIn(0, count - 1) / capacity * capacity
        val end = minOf(count, first + capacity)
        Column {
            if (capacity < count) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = first > 0, onClick = { page(first - capacity) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous reports")
                    }
                    val range = if (end == first + 1) "Report $end" else "Reports ${first + 1}–$end"
                    Text("$range of $count", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                    IconButton(enabled = end < count, onClick = { page(end) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next reports")
                    }
                }
            }
            Rule(strong = true)
            rows.forEach { row ->
                SectionTitle(row.title, Modifier.padding(top = 12.dp, bottom = 8.dp))
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (report in reports.subList(first, end)) {
                        val cell = row.cells[report.index]
                        val status = cell?.label ?: "No finding"
                        val action = if (cell == null) Modifier else Modifier.clickable(
                            role = Role.Button, onClickLabel = "Inspect passage") {
                            inspect(cell.selection)
                        }
                        Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(10.dp)).background(if (cell == null) p.sheet else p.wash)
                            .then(action).clearAndSetSemantics {
                                contentDescription = "${row.title}, ${report.label}, $status"
                            }.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Eyebrow(report.label)
                            Text(status, style = MaterialTheme.typography.labelLarge,
                                color = if (cell == null) p.detail else p.blue)
                        }
                    }
                }
                Rule()
            }
        }
    }
}

@Composable
private fun Language(story: Story, reports: List<Report>, language: List<LanguageFinding>, inspect: (Selection) -> Unit) {
    Body("Tap an example to read the surrounding text. The labels describe how a statement is worded, regardless of whether it’s true.")
    reports.forEach { (index, _, label) ->
        SectionTitle(label, Modifier.padding(top = 20.dp, bottom = 8.dp))
        Rule()
        val examples = language.filter { it.ref.articleIndex == index }.sortedBy { it.ref.sentenceIndex }
        if (examples.isEmpty()) Body("No wording examples identified.", Modifier.padding(top = 8.dp))
        for ((phrase, wording, ref) in examples) {
            val sentence = story.passage(ref) ?: continue
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Inspect wording “$phrase”") {
                inspect(Selection(wording.label(), ref, phrase))
            }.heightIn(min = 56.dp).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Eyebrow(wording.label())
                PassageText(sentence, phrase)
            }
            Rule()
        }
    }
}

@Composable
private fun PassageText(text: String, highlight: String?, size: Int = 19) {
    val p = LocalPalette.current
    val passage = buildAnnotatedString {
        append(text)
        if (highlight != null) text.perspectiveSelection(highlight)?.let { range ->
            addStyle(SpanStyle(color = p.blue, background = p.wash, fontWeight = FontWeight.Medium),
                range.first, range.last + 1)
        }
    }
    Text(passage, fontFamily = Newsreader, fontSize = size.sp, lineHeight = (size + 6).sp, color = p.readingText)
}

@Composable
private fun PassageSheet(story: Story, report: Report, selected: Selection, open: (Article) -> Unit, close: () -> Unit) {
    val (title, ref, highlight) = selected
    val passage = story.passage(ref) ?: return
    ParallaxSheet("Supporting text · ${ref.location()}", report.label, close) {
        SectionTitle(title)
        Spacer(Modifier.height(12.dp))
        if (ref.sentenceIndex > 0) story.passage(ref.copy(sentenceIndex = ref.sentenceIndex - 1))?.let {
            Body(it, Modifier.padding(bottom = 12.dp))
        }
        PassageText(passage, highlight)
        if (ref.sentenceIndex >= 0) story.passage(ref.copy(sentenceIndex = ref.sentenceIndex + 1))?.let {
            Body(it, Modifier.padding(top = 12.dp))
        }
        Spacer(Modifier.height(12.dp))
        OriginalLink(report.article, story.demo, open)
    }
}
