package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

/** Own the immutable article that the sentence index refers to. Never resolve against a later edition. */
internal data class EventCitation(
    val source: Article, val sentence: Int, val role: String, val relation: Relation? = null,
) {
    val passage get() = source.sentences[sentence]
}

internal data class EventClaim(val lead: EventCitation, val citations: List<EventCitation>, val missing: Int) {
    val disputed get() = citations.any { it.relation == Relation.DISAGREES }
}

internal data class EventPage(
    val revision: Long?, val claims: List<EventClaim>, val connections: List<SourceConnection>,
    val overlapGroups: Map<String?, List<RelatedReport>>, val incomplete: Int,
)

internal fun Story.eventPage(): EventPage {
    val rows = mutableListOf<EventClaim>()
    val extracts = sources.map { it.reviewedSentences() }
    val seedText = seed.reviewedSentences()
    fun reports(evidence: List<Evidence>, except: Int? = null) = sources.mapIndexedNotNull { i, source ->
        if (i == except) return@mapIndexedNotNull null
        val entry = evidence.singleOrNull { it.articleIndex == i } ?: return@mapIndexedNotNull null
        val index = entry.sentenceIndex ?: return@mapIndexedNotNull null
        if (!entry.relation.acceptsReference(index) || extracts[i].getOrNull(index).isNullOrBlank()) return@mapIndexedNotNull null
        EventCitation(source, index, entry.relation.label(), entry.relation)
    }
    for (claim in claims) {
        if (seedText.getOrNull(claim.sentenceIndex).isNullOrBlank()) continue
        val matches = reports(claim.evidence)
        val docs = documentsFor(claim.sentenceIndex).mapNotNull { (record, match) ->
            if (!match.relation.acceptsReference(match.sentenceIndex)) return@mapNotNull null
            val label = if (record.kind == RecordKind.IMPORTED_PDF) "Local PDF" else "Record"
            EventCitation(record.article, match.sentenceIndex, "$label · ${match.relation.label()}", match.relation)
        }
        rows.add(EventClaim(EventCitation(seed, claim.sentenceIndex, "Reference"),
            (matches + docs).distinctBy { it.source.url to it.sentence }, sources.size - matches.size))
    }
    for (extra in additions.orEmpty()) {
        if (extracts.getOrNull(extra.articleIndex)?.getOrNull(extra.sentenceIndex).isNullOrBlank()) continue
        val matches = reports(extra.evidence.orEmpty(), extra.articleIndex)
        rows.add(EventClaim(EventCitation(sources[extra.articleIndex], extra.sentenceIndex, "Additional detail"),
            matches, sources.size - matches.size))
    }
    for (detail in overviewEvidence.orEmpty()) {
        if (extracts.getOrNull(detail.articleIndex)?.getOrNull(detail.sentenceIndex).isNullOrBlank()) continue
        rows.add(EventClaim(EventCitation(sources[detail.articleIndex], detail.sentenceIndex, "Accessible report"),
            emptyList(), 0))
    }
    return EventPage(savedAt, rows.sortedByDescending { it.disputed }, sourceConnections(),
        relatedReports.orEmpty().groupBy { it.overlaps },
        claims.size + additions.orEmpty().size + overviewEvidence.orEmpty().size - rows.size)
}
