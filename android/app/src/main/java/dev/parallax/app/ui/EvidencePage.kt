package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EvidencePage(
    story: Story, initialClaim: Int?, gaps: Boolean, find: (Int) -> Unit, act: (Action) -> Unit, close: () -> Unit,
) {
    val heading = if (gaps) "Evidence gaps" else "Evidence quality"
    var selected by rememberSaveable(initialClaim) { mutableStateOf(initialClaim) }
    var picker by rememberSaveable { mutableStateOf(false) }
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    val results by key(story) {
        produceState<List<EvidenceQuality>?>(null) {
            value = withContext(Dispatchers.Default) { story.evidenceQuality() }
        }
    }
    val rows = results.orEmpty()
    val index = rows.indexOfFirst { it.sentenceIndex == selected }.coerceAtLeast(0)
    val row = rows.getOrNull(index)
    val palette = LocalPalette.current
    Box(Modifier.fillMaxSize().background(palette.reading), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, if (gaps) "Back to Overview" else "Back to reader")
                }
                Headline(heading, size = 24)
            }
            Rule()
            if (row == null) {
                Body(if (results == null) "Checking saved passages…" else "No readable claims in this comparison.",
                    Modifier.padding(20.dp))
            } else key(row.sentenceIndex) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp).padding(bottom = 28.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Link("Claim ${index + 1} of ${rows.size}", { picker = true })
                        }
                        IconButton(enabled = index > 0, onClick = { selected = rows[index - 1].sentenceIndex }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous claim")
                        }
                        IconButton(enabled = index < rows.lastIndex, onClick = { selected = rows[index + 1].sentenceIndex }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next claim")
                        }
                    }
                    if (story.demo) Eyebrow("Fictional example · Saved passages", Modifier.padding(bottom = 10.dp))
                    val claim: @Composable () -> Unit = {
                        ClaimEvidence(row, gaps) { find(row.sentenceIndex) }
                    }
                    val sources: @Composable () -> Unit = {
                        MatchedPassages(row, story, act) { sample = it }
                    }
                    BoxWithConstraints {
                        if (maxWidth >= 720.dp * LocalDensity.current.fontScale) {
                            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                Column(Modifier.weight(1f)) { claim() }
                                Column(Modifier.weight(1f)) { sources() }
                            }
                        } else Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                            claim()
                            sources()
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Body("Only saved passages count here. Matches can be mistaken, and checks for names, quotes and figures can miss context. Search leads are excluded.")
                }
            }
        }
    }
    if (picker) {
        ParallaxSheet(heading, "Choose a claim", { picker = false }) {
            rows.forEachIndexed { i, item ->
                ActionRow("${i + 1}. ${item.label}", {
                    selected = item.sentenceIndex
                    picker = false
                }, item.original.text)
            }
        }
    }
    sample?.let { SourceSheet(it) { sample = null } }
}

@Composable
private fun ClaimEvidence(row: EvidenceQuality, gaps: Boolean, find: () -> Unit) {
    val p = LocalPalette.current
    val original = row.original
    Column(Modifier.fillMaxWidth().background(p.blue).padding(start = 3.dp)
        .background(p.wash).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Eyebrow(original.article.publisher.ifBlank { "Original" })
        Snippet(original.text)
        Eyebrow(original.attribution)
    }
    Spacer(Modifier.height(18.dp))
    if (gaps) {
        val issues = remember(row) { row.gaps() }
        if (issues.isEmpty()) Body("These checks found no specific gap in the saved passages.")
        for (issue in issues) {
            SectionTitle(issue.title)
            Body(issue.guidance, Modifier.padding(top = 4.dp, bottom = 14.dp))
        }
    } else {
        Headline(row.label, size = 24)
        Spacer(Modifier.height(6.dp))
        Body(when {
            row.supporting.isEmpty() -> "No other saved passage supports the claim as written."
            row.corroboration.isNotEmpty() ->
                "${row.corroboration.joinToString(" and ")} describe their own observations in different reports. These accounts are separately attributable. Publication independence remains uncertain."
            else -> "Agreement alone can’t establish independent corroboration. Other reports may rely on the same source."
        })
    }
    row.ownershipNote?.let { Body(it, Modifier.padding(top = 8.dp)) }
    Spacer(Modifier.height(10.dp))
    Primary("Find more evidence", find, Modifier.fillMaxWidth())
}

@Composable
private fun MatchedPassages(
    row: EvidenceQuality, story: Story, act: (Action) -> Unit, sample: (Article) -> Unit,
) {
    SectionTitle("Matched passages")
    Spacer(Modifier.height(8.dp))
    Rule(strong = true)
    if (row.matches.isEmpty()) Body("No matching passages in the reviewed extracts.", Modifier.padding(top = 12.dp))
    for (passage in row.matches) {
        val source = passage.article
        val relation = when (passage.relation) {
            Relation.AGREES -> "Supports"
            Relation.DISAGREES -> "Disputes"
            Relation.QUALIFIES -> "Qualifies"
            else -> "Unclear"
        }
        val date = source.publicationLabel(story.savedAt) ?: "Date unknown"
        Column(Modifier.fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionTitle(source.publisher.ifBlank { "Source" })
            if (passage.primary == RecordKind.IMPORTED_PDF) {
                val match = story.documentsFor(row.sentenceIndex).firstOrNull { it.first.article == source }
                val page = match?.second?.sentenceIndex?.let(source::pageLabel)
                Eyebrow(listOfNotNull(source.title, page, relation, "Origin unverified").joinToString(" · "))
            } else Eyebrow(if (passage.primary != null) "Primary record · $relation · $date" else "$relation · $date")
            Snippet(passage.text)
            if (passage.primary == null || passage.anonymous || passage.testimony != null) Eyebrow(passage.attribution)
            when {
                story.demo -> Link("Read sample · ${source.publisher}", { sample(source) })
                source.url.isNotBlank() -> Link("Open ${source.publisher}", { act(Action.Browse(source.url)) })
                else -> Spacer(Modifier.height(8.dp))
            }
        }
        Rule()
    }
}
