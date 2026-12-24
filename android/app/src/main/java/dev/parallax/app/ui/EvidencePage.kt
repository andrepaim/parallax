package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything saved about one claim: how strong the support is, what is missing and each passage. */
@Composable
internal fun EvidencePage(story: Story, claimIndex: Int, find: () -> Unit, act: (Action) -> Unit, close: () -> Unit) {
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    val results by key(story) {
        produceState<List<EvidenceQuality>?>(null) {
            value = withContext(Dispatchers.Default) { story.evidenceQuality() }
        }
    }
    val row = results?.firstOrNull { it.sentenceIndex == claimIndex }
    val number = story.claims.indexOfFirst { it.sentenceIndex == claimIndex } + 1
    Box(Modifier.fillMaxSize().background(LocalPalette.current.reading), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Compare") }
                Headline("Evidence and gaps", size = 24)
            }
            Rule()
            if (row == null) {
                Body(if (results == null) "Checking saved passages…" else "No readable passages for this claim.",
                    Modifier.padding(20.dp))
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 28.dp)) {
                Eyebrow("Claim $number of ${story.claims.size}" + if (story.demo) " · Fictional example" else "",
                    Modifier.padding(bottom = 10.dp))
                BoxWithConstraints {
                    if (maxWidth >= 720.dp * LocalDensity.current.fontScale) {
                        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            Column(Modifier.weight(1f)) { ClaimEvidence(row, find) }
                            Column(Modifier.weight(1f)) { MatchedPassages(row, story, act) { sample = it } }
                        }
                    } else Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        Column { ClaimEvidence(row, find) }
                        Column { MatchedPassages(row, story, act) { sample = it } }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Body("Only saved passages count here. Matches can be mistaken, and checks for names, quotes and figures can miss context. Search leads are excluded.")
            }
        }
    }
    sample?.let { SourceSheet(it) { sample = null } }
}

@Composable
private fun ClaimEvidence(row: EvidenceQuality, find: () -> Unit) {
    val p = LocalPalette.current
    val original = row.original
    Column(Modifier.fillMaxWidth().background(p.blue).padding(start = 3.dp)
        .background(p.wash).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Eyebrow(original.article.publisher.ifBlank { "Original" })
        Snippet(original.text)
        Eyebrow(original.attribution)
    }
    Spacer(Modifier.height(18.dp))
    Headline(row.label, size = 24)
    Spacer(Modifier.height(6.dp))
    Body(when {
        row.supporting.isEmpty() -> "No other saved passage supports the claim as written."
        row.corroboration.isNotEmpty() ->
            "${row.corroboration.joinToString(" and ")} describe their own observations in different reports. These accounts are separately attributable. Publication independence remains uncertain."
        else -> "Agreement alone can’t establish independent corroboration. Other reports may rely on the same source."
    })
    row.ownershipNote?.let { Body(it, Modifier.padding(top = 8.dp)) }
    val issues = remember(row) { row.gaps() }
    if (issues.isNotEmpty()) Headline("What to check", Modifier.padding(top = 22.dp, bottom = 10.dp), size = 24)
    for (issue in issues) {
        SectionTitle(issue.title)
        Body(issue.guidance, Modifier.padding(top = 4.dp, bottom = 14.dp))
    }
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
        val relation = (passage.relation ?: Relation.UNCLEAR).label()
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
