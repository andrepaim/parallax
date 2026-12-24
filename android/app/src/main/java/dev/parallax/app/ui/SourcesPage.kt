package dev.parallax.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

private data class MapLink(
    val first: Int, val second: Int, val reports: List<SourceConnection>, val owner: String?
) {
    fun includes(index: Int) = first == index || second == index
    val citation = reports.any { it.kind == ConnectionKind.CITATION }
    val labels = buildList {
        if (citation) add("Citation")
        if (owner != null) add("Shared owner")
        if (reports.any { it.kind == ConnectionKind.SHARED_CREDIT }) add("Shared agency credit")
        if (reports.any { it.kind == ConnectionKind.WORDING }) add("Shared wording")
    }.joinToString(" · ")
}

private fun Story.mapLinks(names: List<String>): List<MapLink> {
    val reports = sourceConnections()
    return buildList {
        for (i in names.indices) for (j in i + 1 until names.size) {
            val a = names[i]
            val b = names[j]
            val owner = sharedOwner(a, b)
            val links = reports.filter {
                it.first.publisher == a && it.second.publisher == b || it.first.publisher == b && it.second.publisher == a
            }
            if (links.isNotEmpty() || owner != null) add(MapLink(i, j, links, owner))
        }
    }
}

@Composable
internal fun SourcesPage(
    story: Story, act: (Action) -> Unit, publisher: (String) -> Unit, records: () -> Unit, close: () -> Unit
) {
    val names = story.researchPublishers()
    val result by produceState<List<MapLink>?>(null, story) {
        value = withContext(Dispatchers.Default) { story.mapLinks(names) }
    }
    var selected by rememberSaveable(names) { mutableIntStateOf(-1) }
    var edge by remember(story) { mutableStateOf<MapLink?>(null) }
    val openEdge: (MapLink) -> Unit = { edge = it }
    val inspect: (Int) -> Unit = { selected = it }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Compare") }
                Headline("Sources", size = 24)
            }
            Rule()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 28.dp)) map@{
                if (story.demo) Eyebrow("Fictional example · Saved on this device")
                if (!story.seed.restricted) {
                    val saved = story.documents?.records.orEmpty().size
                    ActionRow("Primary sources", records, when (saved) {
                        0 -> "Find public records and studies, or import a PDF"
                        1 -> "1 saved record"
                        else -> "$saved saved records"
                    })
                }
                SectionTitle("Publishers", Modifier.padding(top = 20.dp, bottom = 4.dp))
                Body("Tap a publisher for its reports, owner and policies.", Modifier.padding(bottom = 6.dp))
                Rule()
                names.forEachIndexed { index, name -> ActionRow("${index + 1}. $name", { inspect(index) }, story.titlesFrom(name)) }
                if (names.isEmpty()) Body("No publisher identified for this story.")
                for (report in story.sources.filter { it.publisher !in names }) {
                    if (report.url.isNotBlank()) ActionRow(report.title.ifBlank { "Report" },
                        { act(Action.Browse(report.url)) }, report.publisher.ifBlank { "Publisher unknown" }, external = true)
                }
                if (names.size < 2) return@map
                SectionTitle("Connections", Modifier.padding(top = 24.dp, bottom = 8.dp))
                val links = result
                if (links == null) {
                    Body("Checking saved passages…")
                    return@map
                }
                if (links.isNotEmpty()) {
                    SourceGraph(names, links, inspect, openEdge)
                    Eyebrow("Solid lines show citations or shared ownership. Dashed lines alone show only a shared credit or wording.",
                        Modifier.padding(vertical = 8.dp))
                }
                ConnectionList(names, links, openEdge)
                Spacer(Modifier.height(16.dp))
                Body("Parallax checks accessible English and Portuguese passages for explicit credits and runs of 14 matching words, and compares saved owner disclosures. It can miss translations, paraphrases and uncredited sources. A match alone can’t prove copying, and a missing link can’t prove independence.")
                if (story.seed.restricted) Body("The original text was unavailable for passage checks.", Modifier.padding(top = 8.dp))
            }
        }
    }
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    val link = edge
    val name = names.getOrNull(selected)
    when {
        link != null -> LinkEvidence(story, names, link, act) { edge = null }
        name != null -> ParallaxSheet("Publisher ${selected + 1}", name, { selected = -1 }) {
            ActionRow("Publisher profile", {
                selected = -1
                publisher(name)
            }, story.profileFor(name)?.get(PublisherField.OWNER)?.let { "Owner · ${it.value}" } ?: "Ownership, funding and editorial policies")
            for (report in story.reportsFrom(name)) {
                if (story.demo) ActionRow("Read sample report", { sample = report }, report.title)
                else if (report.url.isNotBlank()) ActionRow("Open report", { act(Action.Browse(report.url)) },
                    report.title.ifBlank { report.url }, external = true)
            }
            SectionTitle("Connections", Modifier.padding(top = 16.dp, bottom = 8.dp))
            result?.let { ConnectionList(names, it.filter { item -> item.includes(selected) }, openEdge) }
        }
    }
    sample?.let { SourceSheet(it) { sample = null } }
}

private fun Story.reportsFrom(publisher: String) = (listOf(seed) + sources).filter { it.publisher == publisher }
private fun Story.titlesFrom(publisher: String) =
    reportsFrom(publisher).map { it.title }.filter { it.isNotBlank() && it != publisher }.joinToString(" · ")

@Composable
private fun ConnectionList(names: List<String>, links: List<MapLink>, show: (MapLink) -> Unit) {
    if (links.isEmpty()) Body("No connections found in the saved evidence.")
    links.forEach { link ->
        ActionRow("${names[link.first]} and ${names[link.second]}", { show(link) }, link.labels)
    }
}

// The list repeats every graph action as text, including intersecting or very short links.
@Composable
private fun SourceGraph(names: List<String>, links: List<MapLink>, inspect: (Int) -> Unit, open: (MapLink) -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val ratio = when (names.size) {
            2 -> 3f
            3, 4 -> 1.45f
            else -> 1f
        }
        BoxWithConstraints(Modifier.widthIn(max = 344.dp).fillMaxWidth().aspectRatio(ratio)) {
            val diameter = 48.dp
            val center = Offset(constraints.maxWidth / 2f, constraints.maxHeight / 2f)
            val radius = with(LocalDensity.current) { diameter.toPx() / 2 }
            val points = List(names.size) { i ->
                val angle = i * 2 * PI / names.size - PI / 2 - PI / names.size
                center + Offset(cos(angle).toFloat() * (center.x - radius), sin(angle).toFloat() * (center.y - radius))
            }
            Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Source network" }.pointerInput(points, links) {
                detectTapGestures { at ->
                    val nearest = links.minByOrNull { it.distanceTo(at, points) }
                    if (nearest != null && nearest.distanceTo(at, points) <= 24.dp.toPx()) open(nearest)
                }
            }) {
                val dashed = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                links.forEach { link ->
                    val direct = link.citation || link.owner != null
                    drawLine(if (direct) p.blue else p.detail, points[link.first], points[link.second],
                        strokeWidth = 2.dp.toPx(), pathEffect = if (direct) null else dashed)
                }
            }
            points.forEachIndexed { index, point ->
                val connected = links.any { it.includes(index) }
                Box(Modifier.offset { IntOffset((point.x - radius).roundToInt(), (point.y - radius).roundToInt()) }
                    .size(diameter).clip(CircleShape).background(if (connected) p.blue else p.secondary)
                    .clickable(role = Role.Button) { inspect(index) }
                    .semantics { contentDescription = "Inspect ${names[index]}" },
                    contentAlignment = Alignment.Center) {
                    Text("${index + 1}", style = MaterialTheme.typography.titleSmall,
                        color = if (connected) p.onBlue else p.ink)
                }
            }
        }
    }
}

private fun MapLink.distanceTo(position: Offset, points: List<Offset>): Float {
    val segment = points[second] - points[first]
    val relative = position - points[first]
    val t = (relative.x * segment.x + relative.y * segment.y) / segment.getDistanceSquared().coerceAtLeast(1f)
    return (relative - segment * t.coerceIn(0f, 1f)).getDistance()
}

@Composable
private fun LinkEvidence(story: Story, names: List<String>, link: MapLink, act: (Action) -> Unit, close: () -> Unit) {
    var sample by remember { mutableStateOf<Article?>(null) }
    fun read(article: Article): (() -> Unit)? = when {
        story.demo -> ({ sample = article })
        article.url.isNotBlank() -> ({ act(Action.Browse(article.url)) })
        else -> null
    }
    val first = names[link.first]
    val second = names[link.second]
    ParallaxSheet("Connection evidence", "$first and $second", close) {
        link.reports.forEach { finding ->
            when (finding.kind) {
                ConnectionKind.CITATION -> {
                    SectionTitle("${finding.first.publisher} cites ${finding.second.publisher}")
                    Body("The citing report names the other outlet. The credit alone doesn’t identify an exact article.")
                }
                ConnectionKind.SHARED_CREDIT -> {
                    SectionTitle("Both credit ${finding.agency}")
                    Body("Each passage credits the same agency. The reports may draw on common reporting.")
                }
                ConnectionKind.WORDING -> {
                    SectionTitle("Shared wording")
                    Body("At least 14 consecutive words match. This similarity doesn’t show who wrote them first.")
                }
            }
            QuoteRow(finding.first, finding.firstPassage, open = read(finding.first))
            if (finding.secondPassage != null) QuoteRow(finding.second, finding.secondPassage, open = read(finding.second))
            Spacer(Modifier.height(18.dp))
        }
        if (link.owner != null) {
            SectionTitle("Shared owner · ${link.owner}")
            Body("Both profiles name the same owner. This doesn’t establish shared editorial decisions.")
            for (name in listOf(first, second)) {
                val fact = story.profileFor(name)?.get(PublisherField.OWNER) ?: continue
                SectionTitle(name, Modifier.padding(top = 14.dp, bottom = 6.dp))
                PublisherEvidence(fact, story.demo, act)
            }
        }
    }
    sample?.let { SourceSheet(it) { sample = null } }
}
