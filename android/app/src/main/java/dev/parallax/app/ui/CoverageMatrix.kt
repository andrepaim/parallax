package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*

@Composable
internal fun CoverageMatrix(story: Story, act: (Action) -> Unit, close: () -> Unit) {
    val rows = remember(story) { story.coverageRows() }
    val count = rows.firstOrNull()?.cells?.size ?: 0
    var gapsOnly by rememberSaveable { mutableStateOf(false) }
    var anchor by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember(story) { mutableStateOf<Inspection?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val width = minOf(maxWidth, 960.dp)
        Column(Modifier.width(width)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Compare")
                }
                Headline("Coverage matrix", size = 24)
            }
            Rule()
            if (rows.isEmpty()) {
                Body("No reviewed passages are available to compare.", Modifier.padding(16.dp))
                return@Column
            }

            // Page whole columns together. Keep the selected report visible after a width change.
            val capacity = ((width - 32.dp) / (136.dp * LocalDensity.current.fontScale)).toInt().coerceIn(1, count)
            val first = anchor.coerceIn(0, count - 1) / capacity * capacity
            val end = minOf(first + capacity, count)
            val empty = gapsOnly && rows.none { it.hasGap }
            if (capacity < count && !empty) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = first > 0, onClick = { anchor = first - capacity }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous reports")
                    }
                    val range = if (end == first + 1) "Report $end" else "Reports ${first + 1}–$end"
                    Text("$range of $count", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                    IconButton(enabled = end < count, onClick = { anchor = end }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next reports")
                    }
                }
                Rule()
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp)) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Original · ${story.seed.publisher}", Modifier.padding(end = 8.dp))
                    Row(Modifier.toggleable(gapsOnly, role = Role.Checkbox, onValueChange = { gapsOnly = it })
                        .heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(gapsOnly, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Gaps only", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Body("Tap a cell to inspect the evidence. A gap means the point wasn’t found in the reviewed text. It doesn’t show deliberate omission.")
                if (empty) {
                    Spacer(Modifier.height(20.dp))
                    SectionTitle("No explicit gaps recorded")
                    Body("Unclear and unassessed results don’t count as gaps.")
                }
                for ((additional, group) in rows.groupBy { it.additional }) {
                    if (gapsOnly && group.none { it.hasGap }) continue
                    Spacer(Modifier.height(20.dp))
                    SectionTitle(if (additional) "Extra details" else "Reviewed claims")
                    Spacer(Modifier.height(8.dp))
                    Rule(strong = true)
                    group.forEachIndexed { index, row ->
                        if (!gapsOnly || row.hasGap) {
                            val name = if (additional) "Detail ${index + 1}" else "Claim ${index + 1}"
                            MatrixRow(row, name, first, end) { cell -> selected = Inspection(row, name, cell) }
                        }
                    }
                }
            }
        }
    }
    selected?.let { EvidenceSheet(it, story.demo, act) { selected = null } }
}

private data class Inspection(val row: CoverageRow, val name: String, val cell: CoverageCell)

private fun CoverageCell.label(additional: Boolean) = when (status) {
    CoverageStatus.ORIGINAL -> if (additional) "Reported here" else "Original"
    CoverageStatus.AGREES -> "Agrees"
    CoverageStatus.QUALIFIES -> "Qualifies"
    CoverageStatus.DISAGREES -> "Disagrees"
    CoverageStatus.NOT_FOUND -> "Not found"
    CoverageStatus.UNCLEAR -> "Unclear"
    CoverageStatus.UNASSESSED -> "Not assessed"
}

@Composable
private fun MatrixRow(row: CoverageRow, name: String, first: Int, end: Int, inspect: (CoverageCell) -> Unit) {
    val p = LocalPalette.current
    val gaps = row.cells.indices.filter { row.cells[it].status == CoverageStatus.NOT_FOUND }
    val hint = when (gaps.size) {
        0 -> ""
        1 -> " · Gap in report ${gaps.single() + 1}"
        else -> " · Gaps in reports ${gaps.joinToString { (it + 1).toString() }}"
    }
    Eyebrow(name + hint, Modifier.padding(top = 12.dp, bottom = 4.dp))
    Text(row.label, Modifier.semantics { heading() }, fontFamily = Newsreader, fontSize = 19.sp,
        lineHeight = 24.sp, color = p.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (index in first until end) {
            val cell = row.cells[index]
            val publisher = cell.article.publisher.ifBlank { "Report ${index + 1}" }
            val label = cell.label(row.additional)
            val origin = cell.status == CoverageStatus.ORIGINAL
            Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp)
                .clip(RoundedCornerShape(10.dp)).background(if (origin) p.wash else p.sheet)
                .clickable(role = Role.Button, onClickLabel = "Inspect evidence") { inspect(cell) }
                .clearAndSetSemantics { contentDescription = "$name, $publisher, $label" }
                .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Reserve the second line so paging past a long name doesn't move later claims.
                Text("${index + 1}. $publisher", style = MaterialTheme.typography.labelMedium, color = p.detail,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (cell.status == CoverageStatus.NOT_FOUND) p.warm else p.blue)
            }
        }
    }
    Rule()
}

@Composable
private fun EvidenceSheet(selection: Inspection, demo: Boolean, act: (Action) -> Unit, close: () -> Unit) {
    val (row, name, cell) = selection
    val source = cell.article
    var sample by remember { mutableStateOf(false) }
    if (sample) {
        SourceSheet(source) { sample = false }
        return
    }
    ParallaxSheet("$name · ${cell.label(row.additional)}", source.publisher.ifBlank { "Source" }, close) {
        if (row.label != cell.passage) {
            Body(row.label)
            Spacer(Modifier.height(12.dp))
            Rule()
            Spacer(Modifier.height(12.dp))
        }
        if (cell.passage != null) Snippet(cell.passage)
        val explanation = when (cell.status) {
            CoverageStatus.NOT_FOUND -> "This point wasn’t found in the reviewed text. It could appear elsewhere. A gap doesn’t show deliberate omission."
            CoverageStatus.UNASSESSED -> "There’s no usable assessment for this report in the saved comparison. That doesn’t establish a gap."
            CoverageStatus.UNCLEAR -> if (cell.passage == null) "The evidence was inconclusive and no passage was saved."
                else "This passage doesn’t clearly resolve the point."
            else -> null
        }
        if (explanation != null) {
            if (cell.passage != null) Spacer(Modifier.height(12.dp))
            Body(explanation)
        }
        Spacer(Modifier.height(16.dp))
        when {
            demo -> ActionRow("Read sample report", { sample = true })
            source.url.isNotBlank() -> ActionRow("Open source", { act(Action.Browse(source.url)) },
                detail = source.title.takeIf { it.isNotBlank() }, external = true)
        }
    }
}
