package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import dev.parallax.app.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EventEntry(state: State, act: (Action) -> Unit) {
    val story = state.story ?: return
    if (!story.hasComparison && story.relatedReports.isNullOrEmpty()) return
    var open by remember(story.seed.url) { mutableStateOf(false) }
    ActionRow("Event evidence", { open = true }, "Claims, shared reporting and excluded copies")
    if (!open) return
    key(story) {
        val page by produceState<EventPage?>(null, story) {
            value = withContext(Dispatchers.Default) { story.eventPage() }
        }
        ParallaxSheet("Event evidence", story.seed.title.ifBlank { story.seed.publisher }, { open = false }) {
            val event = page
            if (event == null) Body("Checking saved passages…")
            else EventBody(event, story, act)
        }
    }
}

@Composable
private fun EventBody(event: EventPage, story: Story, act: (Action) -> Unit) {
    Body(formatSavedAt(event.revision)?.let { "Saved $it" } ?: "Saved time unavailable")
    Body("These are excerpts. Relationships are assessments. Different publishers may rely on the same source.")
    if (event.incomplete > 0) Body("Unavailable references · ${event.incomplete}")
    if (event.claims.isEmpty()) Body("No claims with a usable reference in this version.")
    event.claims.forEachIndexed { index, claim ->
        Spacer(Modifier.height(20.dp))
        Rule(strong = true)
        Eyebrow(if (claim.disputed) "Passages differ" else claim.lead.role)
        Snippet(claim.lead.passage)
        var expanded by remember { mutableStateOf(false) }
        Link(if (expanded) "Hide passages" else "Inspect claim ${index + 1} · ${1 + claim.citations.size} passages",
            { expanded = !expanded })
        if (expanded) {
            for (citation in listOf(claim.lead) + claim.citations) {
                Citation(citation, act, story.demo)
            }
            if (claim.missing > 0) Body("${claim.missing} other reports have no cited passage here.")
        }
    }
    Spacer(Modifier.height(24.dp))
    Headline("Shared reporting", size = 24)
    if (event.connections.isEmpty()) Body("No shared credit or wording identified. Independence is unknown.")
    event.connections.groupBy { it.agency ?: it.kind.name }.forEach { (_, group) ->
        val first = group.first()
        val label = when (first.kind) {
            ConnectionKind.SHARED_CREDIT -> "Credit · ${first.agency}"
            ConnectionKind.WORDING -> "Shared wording"
            ConnectionKind.CITATION -> "Publisher citations"
        }
        Eyebrow(label)
        for (item in group) {
            Body("${item.first.publisher} · ${item.second.publisher}")
            Snippet(item.firstPassage)
            item.secondPassage?.let { Snippet(it) }
        }
    }
    if (event.overlapGroups.isNotEmpty()) {
        Headline("Excluded reports", size = 24)
        Body("These links contribute no claims or additional support.")
        event.overlapGroups.forEach { (url, group) ->
            val source = (listOf(story.seed) + story.sources).firstOrNull { it.url == url }
            val publisher = source?.publisher ?: story.relatedReports.orEmpty().firstOrNull { it.url == url }?.publisher
            Eyebrow(if (publisher == null) "Other exclusions" else "Text overlaps $publisher")
            group.forEach { report ->
                val label = when (report.reason) {
                    RelatedReason.DEPENDENT -> "Possible shared origin"
                    RelatedReason.OVERLAP -> "Similar text"
                    RelatedReason.SAME_PUBLISHER -> "Same publisher · event not checked"
                }
                if (story.demo || !report.url.startsWith("https://")) Body("${report.publisher} · $label")
                else ActionRow(report.title.ifBlank { report.publisher }, { act(Action.Browse(report.url)) },
                    "${report.publisher} · $label", external = true)
            }
        }
    }
}

@Composable
private fun Citation(citation: EventCitation, act: (Action) -> Unit, demo: Boolean) {
    val article = citation.source
    Rule()
    Eyebrow("${citation.role} · ${article.publisher}")
    Body(article.title)
    Body((article.publicationLabel() ?: "Date unavailable") + " · Sentence ${citation.sentence + 1}")
    Snippet(citation.passage)
    if (!demo && !article.pasted && article.url.startsWith("https://"))
        Link("Open original", { act(Action.Browse(article.url)) })
}
