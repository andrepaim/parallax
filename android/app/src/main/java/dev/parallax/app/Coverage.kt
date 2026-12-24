package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

internal enum class CoverageStatus { ORIGINAL, AGREES, QUALIFIES, DISAGREES, NOT_FOUND, UNCLEAR, UNASSESSED }

internal data class CoverageCell(val article: Article, val status: CoverageStatus, val passage: String?)

internal data class CoverageRow(val label: String, val additional: Boolean, val cells: List<CoverageCell>) {
    val hasGap get() = cells.any { it.status == CoverageStatus.NOT_FOUND }
}

/** The only words Parallax uses for how a passage relates to a claim. */
internal fun Relation.label() = when (this) {
    Relation.AGREES -> "Agrees"
    Relation.QUALIFIES -> "Adds context"
    Relation.DISAGREES -> "Differs"
    Relation.NOT_FOUND -> "Not found"
    Relation.UNCLEAR -> "Unclear"
}

internal fun CoverageStatus.label(additional: Boolean = false) = when (this) {
    CoverageStatus.ORIGINAL -> if (additional) "Reported here" else "Original"
    CoverageStatus.AGREES -> Relation.AGREES.label()
    CoverageStatus.QUALIFIES -> Relation.QUALIFIES.label()
    CoverageStatus.DISAGREES -> Relation.DISAGREES.label()
    CoverageStatus.NOT_FOUND -> Relation.NOT_FOUND.label()
    CoverageStatus.UNCLEAR -> Relation.UNCLEAR.label()
    CoverageStatus.UNASSESSED -> "Not assessed"
}

/** Counts reports with a passage. Gaps and unclear results never read as agreement or conflict. */
internal fun Story.claimTally(claim: Claim): String {
    val counts = sources.mapIndexed { index, source -> source.assessment(index, claim.evidence).status }
        .groupingBy { it }.eachCount()
    return listOfNotNull(
        counts[CoverageStatus.AGREES]?.let { if (it == 1) "1 agrees" else "$it agree" },
        counts[CoverageStatus.QUALIFIES]?.let { if (it == 1) "1 adds context" else "$it add context" },
        counts[CoverageStatus.DISAGREES]?.let { if (it == 1) "1 differs" else "$it differ" }
    ).joinToString(" · ").ifEmpty { "No matching passages" }
}

private val exampleLabels = listOf("Which buses are free?", "What will it cost?", "Will ridership rise?")

internal fun Story.claimLabel(index: Int): String {
    if (demo) exampleLabels.getOrNull(index)?.let { return it }
    return seed.sentences[claims[index].sentenceIndex]
}

/** Resolve only saved references within the same extracts used by the comparison. */
internal fun Article.assessment(
    index: Int, evidence: List<Evidence>, extract: List<String> = reviewedSentences()
): CoverageCell {
    val unassessed = CoverageCell(this, CoverageStatus.UNASSESSED, null)
    val item = evidence.singleOrNull { it.articleIndex == index } ?: return unassessed
    if (extract.none { it.isNotBlank() } || !item.relation.acceptsReference(item.sentenceIndex)) return unassessed
    val passage = item.sentenceIndex?.let { extract.getOrNull(it)?.takeIf(String::isNotBlank) ?: return unassessed }
    val status = when (item.relation) {
        Relation.NOT_FOUND -> CoverageStatus.NOT_FOUND
        Relation.UNCLEAR -> CoverageStatus.UNCLEAR
        Relation.AGREES -> CoverageStatus.AGREES
        Relation.QUALIFIES -> CoverageStatus.QUALIFIES
        Relation.DISAGREES -> CoverageStatus.DISAGREES
    }
    return CoverageCell(this, status, passage)
}

internal fun Story.coverageRows(): List<CoverageRow> {
    val original = seed.reviewedSentences()
    if (original.none { it.isNotBlank() } || sources.isEmpty()) return emptyList()
    val extracts = sources.map { it.reviewedSentences() }

    return buildList {
        claims.forEachIndexed { index, claim ->
            val text = original.getOrNull(claim.sentenceIndex)?.takeIf(String::isNotBlank) ?: return@forEachIndexed
            val cells = listOf(CoverageCell(seed, CoverageStatus.ORIGINAL, text)) +
                sources.mapIndexed { i, article -> article.assessment(i, claim.evidence, extracts[i]) }
            add(CoverageRow(claimLabel(index), false, cells))
        }
        for (detail in additions.orEmpty()) {
            val text = extracts.getOrNull(detail.articleIndex)?.getOrNull(detail.sentenceIndex)
                ?.takeIf(String::isNotBlank) ?: continue
            val seedStatus = if (detail.seedNotFound == true) CoverageStatus.NOT_FOUND else CoverageStatus.UNASSESSED
            val cells = listOf(CoverageCell(seed, seedStatus, null)) + sources.mapIndexed { index, article ->
                if (index == detail.articleIndex) CoverageCell(article, CoverageStatus.ORIGINAL, text)
                else article.assessment(index, detail.evidence.orEmpty(), extracts[index])
            }
            add(CoverageRow(text, true, cells))
        }
    }
}
