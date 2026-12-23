package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State

@Composable
internal fun Comparison(
    state: State,
    selected: Int,
    act: (Action) -> Unit,
    openAccount: () -> Unit,
    selectClaim: (Int) -> Unit,
    showInArticle: (Int) -> Unit,
    reviewSources: () -> Unit,
    openMatrix: () -> Unit,
    openPerspectives: () -> Unit,
) {
    val story = state.story ?: return
    val restricted = story.seed.restricted
    val needsHeadline = restricted && story.seed.title.isBlank()
    val busy = state.progress.isNotEmpty()
    var headline by rememberSaveable { mutableStateOf("") }
    val claimIndex = story.claims.indexOfFirst { it.sentenceIndex == selected }.coerceAtLeast(0)
    val rows = remember(story) { story.coverageRows() }
    val hasResults = if (restricted) !story.overviewEvidence.isNullOrEmpty() else story.claims.isNotEmpty() || rows.isNotEmpty()

    val reports = remember(story) { story.perspectiveArticles().size }
    if (reports >= 2) {
        ActionRow("Perspectives", openPerspectives, if (story.perspectives == null)
            "Compare headlines and explore how $reports reports tell the story"
        else "Headlines, framing, voices and language · $reports reports")
    }
    if (hasResults) {
        story.notes.firstOrNull()?.takeIf { it.startsWith("Kept the last") || it.startsWith("This article changed") }?.let {
            Body(it, color = LocalPalette.current.warm)
            Spacer(Modifier.height(12.dp))
        }
        if (restricted) {
            AdditionalCoverage(story, act)
            Link("Review sources and limits", reviewSources)
        } else {
            if (rows.isNotEmpty()) {
                val gaps = rows.count { it.hasGap }
                val detail = when (gaps) {
                    0 -> "Compare passages across ${story.sources.size + 1} sources"
                    1 -> "${story.sources.size + 1} sources · 1 row with gaps"
                    else -> "${story.sources.size + 1} sources · $gaps rows with gaps"
                }
                ActionRow("Coverage matrix", openMatrix, detail)
            }
            if (story.claims.isNotEmpty()) {
                ClaimComparison(story, claimIndex, selectClaim, showInArticle, act)
            } else {
                AdditionalCoverage(story, act)
            }
        }
    } else {
        Eyebrow(if (restricted) "Original article unavailable" else story.seed.publisher)
        Spacer(Modifier.height(8.dp))
        Headline(if (restricted) "Accessible coverage" else "Compare sources", size = 32)
        if (!needsHeadline) {
            Spacer(Modifier.height(16.dp))
            Text(story.seed.title, fontFamily = Newsreader, fontSize = 20.sp, lineHeight = 26.sp)
            Spacer(Modifier.height(16.dp))
            Rule()
        }
        Spacer(Modifier.height(12.dp))
        when {
            busy -> Body("You can keep reading while this request runs.")
            story.notes.isNotEmpty() -> story.notes.forEach {
                Body(it)
                Spacer(Modifier.height(8.dp))
            }
            restricted -> Body("Search for reporting on the same event using the public headline and publisher details.")
            else -> Body("See which claims other publishers support, qualify or dispute. Each match links back to its source.")
        }
        if (needsHeadline) {
            Spacer(Modifier.height(16.dp))
            Field(headline, { headline = it.take(300) }, "Enter the public headline")
        }
    }
    val readableCount = story.sources.count { !it.restricted } + if (restricted) 0 else 1
    if (readableCount >= 2) {
        SourceConnections(story, act)
    }
    if (story.demo || busy) return

    Spacer(Modifier.height(20.dp))
    if (!state.connected) {
        Body(if (hasResults) "Connect ChatGPT to refresh coverage or add sources."
            else "Connect ChatGPT to find related reporting.")
        Spacer(Modifier.height(12.dp))
        Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
    } else {
        ComparisonActions(restricted, hasResults, headline.takeIf { needsHeadline }, act)
    }
}

@Composable
internal fun SourceSheet(source: Article, close: () -> Unit) {
    ParallaxSheet("Fictional source", source.publisher, close) {
        source.sentences.filter(String::isNotBlank).forEach {
            Spacer(Modifier.height(16.dp))
            Snippet("“$it”")
        }
    }
}

@Composable
private fun ClaimComparison(
    story: Story,
    index: Int,
    selectClaim: (Int) -> Unit,
    showInArticle: (Int) -> Unit,
    act: (Action) -> Unit,
) {
    val p = LocalPalette.current
    val claims = story.claims
    val claim = claims[index]
    var picker by rememberSaveable { mutableStateOf(false) }
    var sample by remember { mutableStateOf<Article?>(null) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton(onClick = { picker = true }, contentPadding = PaddingValues(0.dp)) {
                Text("Claim ${index + 1} of ${claims.size}", fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp))
            }
        }
        IconButton(enabled = index > 0, onClick = { selectClaim(claims[index - 1].sentenceIndex) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous claim")
        }
        IconButton(enabled = index < claims.lastIndex, onClick = { selectClaim(claims[index + 1].sentenceIndex) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next claim")
        }
    }
    if (picker) {
        ParallaxSheet("Compare", "Choose a claim", { picker = false }) {
            claims.forEachIndexed { i, entry ->
                Row(Modifier.fillMaxWidth().clickable {
                    picker = false
                    selectClaim(entry.sentenceIndex)
                }.heightIn(min = 52.dp).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", color = p.detail, modifier = Modifier.padding(end = 12.dp))
                    Text(story.claimLabel(i), fontFamily = Newsreader, fontSize = 18.sp, lineHeight = 24.sp,
                        color = if (index == i) p.blue else p.ink, modifier = Modifier.weight(1f))
                    if (index == i) Icon(Icons.Default.Check, "Selected", tint = p.blue)
                }
                Rule()
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)
        .background(p.wash, RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(p.blue))
        Column(Modifier.padding(16.dp)) {
            Eyebrow(story.seed.publisher)
            Spacer(Modifier.height(6.dp))
            Text(story.seed.sentences[claim.sentenceIndex], color = p.ink, fontFamily = Newsreader,
                fontSize = 20.sp, lineHeight = 26.sp)
        }
    }
    Spacer(Modifier.height(16.dp))
    val assessments = remember(story, claim) {
        story.sources.mapIndexed { i, article -> article.assessment(i, claim.evidence) }
    }
    val matched = assessments.count { it.passage != null }
    val summary = if (story.demo) claim.exampleExplanation else null
    if (summary != null) Body(summary, color = p.ink)
    else if (story.sources.isNotEmpty()) Body("$matched of ${story.sources.size} sources have a passage for this claim.")
    Spacer(Modifier.height(20.dp))
    SectionTitle("How other sources put it")
    if (claim.evidence.isEmpty()) {
        Spacer(Modifier.height(12.dp))
        Body("No matching evidence was found in the reviewed text for this claim.")
    }
    assessments.forEach { (source, status, passage) ->
        val label = when (status) {
            CoverageStatus.AGREES -> "Agrees"
            CoverageStatus.QUALIFIES -> "Adds context"
            CoverageStatus.DISAGREES -> "Differs"
            CoverageStatus.NOT_FOUND -> "Not found in reviewed text"
            CoverageStatus.UNCLEAR -> "Unclear"
            CoverageStatus.UNASSESSED -> "Not assessed"
            CoverageStatus.ORIGINAL -> "Original"
        }
        QuoteRow(source, passage, label, open = when {
            story.demo -> ({ sample = source })
            source.url.isNotBlank() -> ({ act(Action.Browse(source.url)) })
            else -> null
        })
    }
    sample?.let { SourceSheet(it) { sample = null } }
    Link("Return to passage", { showInArticle(claim.sentenceIndex) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuoteRow(source: Article, quote: String?, relation: String? = null, open: (() -> Unit)? = null) {
    val p = LocalPalette.current
    val clickable = if (open != null) Modifier.clickable(onClickLabel = "Open source", onClick = open) else Modifier
    Column(Modifier.fillMaxWidth().then(clickable).heightIn(min = 48.dp).padding(vertical = 14.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(source.publisher.ifBlank { "Source" }, color = p.ink, fontFamily = Inter,
                    fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f, fill = false))
                if (open != null) {
                    Spacer(Modifier.width(4.dp))
                    OpenExternalIcon()
                }
            }
            if (relation != null) Text(relation, color = p.detail, fontFamily = Inter,
                fontSize = 13.sp, lineHeight = 20.sp)
        }
        if (!quote.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Snippet(if (quote.first() in "“\"‘") quote else "“$quote”")
        }
    }
    Rule()
}

private enum class Request { ADD_URLS, CONFIRM_URLS, CONFIRM_SEARCH }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparisonActions(restricted: Boolean, hasResults: Boolean, headline: String?, act: (Action) -> Unit) {
    var request by rememberSaveable { mutableStateOf<Request?>(null) }
    var extra by rememberSaveable { mutableStateOf("") }
    val ready = headline == null || headline.isNotBlank()
    val label = when {
        restricted -> "Find accessible coverage"
        hasResults -> "Compare again"
        else -> "Compare sources"
    }
    if (hasResults) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Secondary(if (restricted) "Find more reports" else label, { request = Request.CONFIRM_SEARCH })
            Secondary("Add sources", { request = Request.ADD_URLS })
        }
    } else {
        Primary(label, { request = Request.CONFIRM_SEARCH }, Modifier.fillMaxWidth(), ready)
        if (ready) Link("Add source URLs", { request = Request.ADD_URLS })
    }
    if (request == Request.ADD_URLS) {
        AlertDialog(
            onDismissRequest = { request = null },
            title = { Text("Add sources", fontFamily = Newsreader) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Body("Enter one article URL per line. Parallax will check these links alongside existing matches.")
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(extra, { extra = it }, label = { Text("Source URLs") },
                        minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = extra.isNotBlank(), onClick = { request = Request.CONFIRM_URLS }) { Text("Continue") }
            },
            dismissButton = { TextButton(onClick = { request = null }) { Text("Cancel") } }
        )
    } else if (request != null) {
        val manual = request == Request.CONFIRM_URLS
        AlertDialog(
            onDismissRequest = { request = null },
            title = { Text(if (restricted) "Find other reports?" else "Compare this story?", fontFamily = Newsreader) },
            text = {
                Body(when {
                    restricted -> "ChatGPT will receive the headline, publisher, public date and description when available, and excerpts from accessible reports to match this event. This may count toward your usage allowance. The original body is unavailable."
                    manual -> "ChatGPT will receive event details and article excerpts from the original and the supplied or previously matched reports. This may count toward your usage allowance. Check the original sources for context."
                    else -> "ChatGPT will receive event details and article excerpts. Automatic search also sends the public article URL without query parameters, or just the host for a pasted copy. This may count toward your usage allowance. Results may be incomplete. Check the original sources for context."
                }, Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = if (manual) extra.lines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
                    request = null
                    act(Action.Compare(urls, headline))
                }) { Text(if (restricted) "Find reports" else "Compare sources") }
            },
            dismissButton = { TextButton(onClick = { request = null }) { Text("Not now") } }
        )
    }
}
