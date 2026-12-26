package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads top to bottom: summary, claims, extra details, further reading, then ways to refresh. */
@Composable
internal fun Comparison(
    state: State,
    selected: Int,
    table: Boolean,
    showTable: (Boolean) -> Unit,
    act: (Action) -> Unit,
    openAccount: () -> Unit,
    selectClaim: (Int) -> Unit,
    claimAnchor: (Int) -> Modifier,
    showInArticle: (Int) -> Unit,
    inspectEvidence: (Int) -> Unit,
    openPerspectives: () -> Unit,
    openSources: () -> Unit,
    openUpdates: () -> Unit,
) {
    val story = state.story ?: return
    val restricted = story.seed.restricted
    val needsHeadline = restricted && story.seed.title.isBlank()
    val busy = state.progress.isNotEmpty()
    var headline by rememberSaveable { mutableStateOf("") }
    val hasRows = remember(story) { story.coverageRows().isNotEmpty() }
    val hasResults = if (restricted) !story.overviewEvidence.isNullOrEmpty() else story.claims.isNotEmpty() || hasRows
    val actions: @Composable () -> Unit = {
        if (!story.demo && !busy) {
            Spacer(Modifier.height(20.dp))
            if (!state.connected) {
                Body(if (hasResults) "Connect ChatGPT to refresh coverage or add sources."
                    else "Connect ChatGPT to find related reporting.")
                Spacer(Modifier.height(12.dp))
                Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
            } else ComparisonActions(state, restricted, hasResults, headline.takeIf { needsHeadline }, act)
        }
    }

    if (!busy && state.connected && !restricted) TopicComparison(state, act)
    EventEntry(state, act)
    if (story.unread) ActionRow("Unread changes", openUpdates, "Review in Updates")
    if (hasResults) {
        val warning = story.notes.firstOrNull()
            ?.takeIf { it.startsWith("Kept the last") || it.startsWith("This article changed") }
        if (warning != null) Body(warning, Modifier.padding(bottom = 12.dp), LocalPalette.current.warm)
        if (restricted) AdditionalCoverage(story, act)
        else {
            if (story.summary.isNotBlank()) {
                Headline("At a glance", size = 28)
                Snippet(story.summary, Modifier.padding(top = 10.dp, bottom = 22.dp))
            }
            if (hasRows) {
                FlowRow(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween,
                    itemVerticalAlignment = Alignment.CenterVertically) {
                    Headline(if (story.claims.isEmpty()) "Reporting" else "Claims", size = 24)
                    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice("List", !table, { showTable(false) })
                        Choice("Table", table, { showTable(true) })
                    }
                }
            }
            if (table && hasRows) CoverageTable(story, act)
            else {
                if (story.claims.isNotEmpty())
                    ClaimList(story, selected, selectClaim, claimAnchor, showInArticle, inspectEvidence, act)
                AdditionalCoverage(story, act)
            }
        }
        val limits = story.notes.filter { it != warning }
        if (limits.isNotEmpty() || restricted) {
            SectionTitle("What to keep in mind", Modifier.padding(top = 22.dp))
            if (restricted) Body("The reports may describe a different event. Check the dates and the publisher’s account.",
                Modifier.padding(top = 8.dp))
            limits.forEach { Body(it, Modifier.padding(top = 8.dp)) }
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
            else -> Body("See which claims other reports agree with, add context to or differ from. Each match links back to its source.")
        }
        if (needsHeadline) {
            Spacer(Modifier.height(16.dp))
            Field(headline, { headline = it.take(300) }, "Enter the public headline")
        }
        actions()
    }

    Spacer(Modifier.height(24.dp))
    SectionTitle("More on this story", Modifier.padding(bottom = 6.dp))
    Rule()
    val reports = remember(story) { story.perspectiveArticles().size }
    if (reports >= 2) ActionRow("Perspectives", openPerspectives, "Headlines, framing, voices and language")
    ActionRow("Sources", openSources, "Publishers, connections and primary records")
    ActionRow("Updates", openUpdates, if (story.followed) "Following · Check for developments" else "Timeline, changes and revisions")
    if (hasResults) actions()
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

/** Marks every claim as closed. Any other index that isn't a claim opens the first one. */
internal const val NO_CLAIM = -2

@Composable
private fun ClaimList(
    story: Story,
    selected: Int,
    selectClaim: (Int) -> Unit,
    claimAnchor: (Int) -> Modifier,
    showInArticle: (Int) -> Unit,
    inspectEvidence: (Int) -> Unit,
    act: (Action) -> Unit,
) {
    val p = LocalPalette.current
    val open = if (selected == NO_CLAIM) -1 else story.claims.indexOfFirst { it.sentenceIndex == selected }.coerceAtLeast(0)
    val tallies = remember(story) { story.claims.map(story::claimTally) }
    Rule(strong = true)
    story.claims.forEachIndexed { index, claim ->
        val expanded = index == open
        Column(claimAnchor(claim.sentenceIndex).fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
                selectClaim(if (expanded) NO_CLAIM else claim.sentenceIndex)
            }.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .heightIn(min = 56.dp).padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${index + 1}", style = MaterialTheme.typography.titleSmall, color = p.detail)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(story.claimLabel(index), color = p.ink, fontFamily = Newsreader, fontSize = 20.sp, lineHeight = 26.sp)
                    Text(tallies[index], color = p.blue, style = MaterialTheme.typography.labelLarge)
                }
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = p.detail)
            }
            if (expanded) ClaimDetails(story, index, showInArticle, inspectEvidence, act)
        }
        Rule()
    }
}

@Composable
private fun ClaimDetails(
    story: Story, index: Int, showInArticle: (Int) -> Unit, inspectEvidence: (Int) -> Unit, act: (Action) -> Unit
) {
    val p = LocalPalette.current
    val claim = story.claims[index]
    var sample by remember { mutableStateOf<Article?>(null) }
    val sentence = story.seed.sentences[claim.sentenceIndex]
    if (sentence != story.claimLabel(index)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .background(p.wash, RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(p.blue))
            Column(Modifier.padding(16.dp)) {
                Eyebrow(story.seed.publisher)
                Spacer(Modifier.height(6.dp))
                Snippet(sentence)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
    if (story.demo && claim.exampleExplanation != null) {
        Body(claim.exampleExplanation, Modifier.padding(bottom = 8.dp), p.ink)
    }
    if (claim.evidence.isEmpty()) Body("No matching evidence was found in the reviewed text for this claim.",
        Modifier.padding(vertical = 8.dp))
    val assessments = remember(story, claim) {
        story.sources.mapIndexed { i, article -> article.assessment(i, claim.evidence) }
    }
    for ((source, status, passage) in assessments) {
        QuoteRow(source, passage, status.label(), open = when {
            story.demo -> ({ sample = source })
            source.url.isNotBlank() -> ({ act(Action.Browse(source.url)) })
            else -> null
        })
    }
    val quality by produceState<String?>(null, story, claim) {
        value = withContext(Dispatchers.Default) { story.evidenceLabels()[claim.sentenceIndex] }
    }
    ActionRow("Evidence and gaps", { inspectEvidence(claim.sentenceIndex) }, quality ?: "What supports this claim and what is missing")
    Link("Show in article", { showInArticle(claim.sentenceIndex) })
    sample?.let { SourceSheet(it) { sample = null } }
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
private fun ComparisonActions(
    state: State, restricted: Boolean, hasResults: Boolean, headline: String?, act: (Action) -> Unit
) {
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
        RequestConfirmation(state, act,
            title = if (restricted) "Find other reports?" else "Compare this story?",
            detail = when {
                restricted -> "ChatGPT will receive the headline, publisher, public date and description when available, and excerpts from accessible reports to match this event. This may count toward your usage allowance. The original body is unavailable."
                manual -> "ChatGPT will receive event details and article excerpts from the original and the supplied or previously matched reports. This may count toward your usage allowance. Check the original sources for context."
                else -> "ChatGPT will receive event details and article excerpts. Automatic search also sends the public article URL without query parameters, or just the host for a pasted copy. This may count toward your usage allowance. Results may be incomplete. Check the original sources for context."
            },
            confirm = if (restricted) "Find reports" else "Compare sources",
            dismiss = { request = null }) {
            val urls = if (manual) extra.lines().map { it.trim() }.filter { it.isNotEmpty() } else emptyList()
            act(Action.Compare(urls, headline))
        }
    }
}
