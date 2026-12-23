package dev.parallax.app

/** Preserve the article and sentence indices in their own copy, including unreviewed revision text. */
internal data class SavedPassage(val story: Story, val ref: PassageRef) {
    val article get() = if (ref.articleIndex == -1) story.seed else story.sources[ref.articleIndex]
    val text get() = when {
        ref.sentenceIndex == -1 -> article.title
        article.restricted -> ""
        else -> article.sentences[ref.sentenceIndex]
    }
}

internal data class TimelineReport(val evidence: SavedPassage, val published: String?, val firstSeen: Long?)
internal enum class ChangeKind { REPORT, PASSAGE, FIGURE, DISAGREEMENT, PERSPECTIVE, CORRECTION, HEADLINE, REMOVED }
internal data class Change(val kind: ChangeKind, val evidence: List<SavedPassage>, val explanation: String? = null)
internal data class Revision(
    val before: SavedPassage,
    val after: SavedPassage,
    val removed: List<SavedPassage>,
    val added: List<SavedPassage>
)
internal data class Evolution(
    val timeline: List<TimelineReport>,
    val developments: List<Change>,
    val changes: List<Change>,
    val revisions: List<Revision>
)

// Discovery already strips trackers and fragments. Only the local example uses empty URLs.
internal fun Article.reportId(): String = url.ifBlank {
    if (pageNumbers == null) "sample:$publisher"
    else "pdf:$title:$pageNumbers:" + sentences.joinToString("\u0000")
}

private data class FindingId(val kind: ChangeKind, val explanation: String?, val citations: List<Pair<String, String>>)

private fun Change.findingId(): FindingId {
    // A rewritten passage about an existing angle or speaker is not a new perspective.
    val citations = if (kind == ChangeKind.PERSPECTIVE) emptyList() else evidence.map { it.article.reportId() to it.text }
    return FindingId(kind, explanation, citations)
}

/** Compare the last readable copy of each URL, even if one check in between could not find it. */
internal fun evolution(versions: List<Story>): Evolution {
    val reports = linkedMapOf<String, TimelineReport>()
    val readable = mutableMapOf<String, SavedPassage>()
    val revisions = mutableListOf<Revision>()
    val developments = mutableListOf<Change>()
    val findings = mutableSetOf<FindingId>()
    var latest = emptyList<Change>()
    for ((position, story) in versions.takeLast(PREVIOUS_LIMIT + 1).withIndex()) {
        val changes = mutableListOf<Change>()
        val seen = mutableSetOf<String>()
        val newText = mutableSetOf<PassageRef>()
        for (index in -1 until minOf(8, story.sources.size)) {
            val headline = SavedPassage(story, PassageRef(index, -1))
            val article = headline.article
            val id = article.reportId()
            if (!seen.add(id)) continue
            val passages = headline.body()
            val lead = passages.firstOrNull() ?: headline.takeIf { it.text.isNotBlank() } ?: continue
            val first = reports[id]
            if (first == null) {
                reports[id] = TimelineReport(lead, article.publicationLabel(story.savedAt), story.savedAt)
            } else if (first.published == null) {
                // A later copy can supply missing metadata, but cannot move the first observation.
                val date = article.publicationLabel(first.firstSeen ?: story.savedAt)
                if (date != null) reports[id] = TimelineReport(lead, date, first.firstSeen)
            }
            if (passages.isEmpty()) continue

            val previous = readable.put(id, headline)
            if (previous == null) {
                if (position > 0) {
                    passages.mapTo(newText) { it.ref }
                    changes.add(Change(if (first == null) ChangeKind.REPORT else ChangeKind.PASSAGE, listOf(lead)))
                    changes.addNotices(listOf(headline) + passages)
                }
                continue
            }
            if (previous.text == headline.text && previous.article.sentences == article.sentences) continue
            val old = previous.body()
            val removed = old.unmatched(passages)
            val added = passages.unmatched(old)
            if (previous.text == headline.text && removed.isEmpty() && added.isEmpty()) continue
            val revision = Revision(previous, headline, removed, added)
            added.mapTo(newText) { it.ref }
            revisions.add(revision)
            changes.addRevision(revision)
        }

        // Ignore source order and repeated assessments of the same passages. Never compare
        // raw indices across snapshots, or infer a disagreement just from different numbers.
        for (finding in story.findings()) {
            if (findings.add(finding.findingId()) && finding.evidence.any { it.ref in newText }) changes.add(finding)
        }
        latest = changes.highlights()
        developments.addAll(latest)
    }
    val timeline = reports.values.sortedBy { it.published ?: "~" }
    return Evolution(timeline, developments, latest, revisions.asReversed())
}

// Cycle through change types so one long rewrite does not hide the other reports.
private fun List<Change>.highlights(): List<Change> {
    val groups = distinctBy { Triple(it.kind, it.explanation, it.evidence.map { p -> p.ref }) }
        .groupBy { it.kind }.values
    val limit = 12
    return (0 until limit).asSequence().flatMap { index -> groups.mapNotNull { it.getOrNull(index) } }.take(limit).toList()
}

private fun SavedPassage.body(): List<SavedPassage> {
    if (article.restricted) return emptyList()
    return article.sentences.take(160).mapIndexedNotNull { index, text ->
        if (text.isBlank()) null else SavedPassage(story, PassageRef(ref.articleIndex, index))
    }
}

// Count occurrences, preserving source order and duplicates without treating a move as a deletion.
private fun List<SavedPassage>.unmatched(other: List<SavedPassage>): List<SavedPassage> {
    val remaining = other.groupingBy { it.text }.eachCount().toMutableMap()
    return filter { passage ->
        val count = remaining[passage.text] ?: 0
        if (count > 0) remaining[passage.text] = count - 1
        count == 0
    }
}

private val correction = Regex(
    """^(?:(?:corrections?|correção|retificação|errata|nota de correção|corrigimos)\s*[:—–-]|""" +
        """(?:an earlier|a previous) version of this (?:article|story|report) (?:incorrectly|misstated|misidentified)\b|""" +
        """(?:uma )?versão anterior dest[ae] (?:texto|matéria|reportagem) (?:errou|informou incorretamente)\b)""",
    RegexOption.IGNORE_CASE
)

private fun MutableList<Change>.addNotices(passages: List<SavedPassage>) {
    for (passage in passages) {
        if (correction.containsMatchIn(passage.text.trimStart())) add(Change(ChangeKind.CORRECTION, listOf(passage)))
    }
}

private val number = Regex("""(?<![\p{L}\d])[-+]?\d++(?:[.,]\d++)*+(?![\p{L}\d])""")

private fun SavedPassage.figureContext(): String? {
    if (text.none { it.isDigit() } || text.none { it.isLetter() }) return null
    val pattern = number.replace(text, "#")
    return pattern.takeUnless { it == text }
}

private fun MutableList<Change>.addRevision(revision: Revision) {
    val (before, after, removed, added) = revision
    if (before.text != after.text) {
        add(Change(ChangeKind.HEADLINE, listOf(before, after)))
        if (before.figureContext()?.let { it == after.figureContext() } == true) {
            add(Change(ChangeKind.FIGURE, listOf(before, after)))
        }
        addNotices(listOf(after))
    }
    if (added.isEmpty() && removed.isNotEmpty()) {
        add(Change(ChangeKind.REMOVED, listOf(removed.first(), after)))
    }
    // Only pair a single old and new passage with identical non-numeric wording.
    val old = removed.groupBy { it.figureContext() }
    for ((context, matches) in added.groupBy { it.figureContext() }) {
        val prior = old[context]?.singleOrNull()
        if (context != null && prior != null && matches.size == 1) {
            add(Change(ChangeKind.FIGURE, listOf(prior, matches.first())))
            addNotices(matches)
        } else {
            for (passage in matches) {
                val kind = if (correction.containsMatchIn(passage.text.trimStart())) ChangeKind.CORRECTION else ChangeKind.PASSAGE
                add(Change(kind, listOf(passage)))
            }
        }
    }
}

private fun Story.findings(): List<Change> = buildList {
    fun cite(ref: PassageRef): SavedPassage? {
        if (ref.sentenceIndex < 0 || passage(ref) == null) return null
        return SavedPassage(this@findings, ref)
    }
    fun disagreements(origin: SavedPassage, assessments: List<Evidence>) {
        val counts = assessments.groupingBy { it.articleIndex }.eachCount()
        for (item in assessments) {
            if (item.relation != Relation.DISAGREES || item.articleIndex < 0 ||
                counts[item.articleIndex] != 1) continue
            val counter = cite(PassageRef(item.articleIndex, item.sentenceIndex ?: continue)) ?: continue
            if (origin.article.reportId() == counter.article.reportId()) continue
            add(Change(ChangeKind.DISAGREEMENT, listOf(origin, counter)))
        }
    }
    for (claim in claims) {
        val origin = cite(PassageRef(-1, claim.sentenceIndex)) ?: continue
        disagreements(origin, claim.evidence)
    }
    for (detail in additions.orEmpty() + overviewEvidence.orEmpty()) {
        if (detail.articleIndex < 0) continue
        val origin = cite(PassageRef(detail.articleIndex, detail.sentenceIndex)) ?: continue
        add(Change(ChangeKind.PASSAGE, listOf(origin)))
        disagreements(origin, detail.evidence.orEmpty())
    }
    val analysis = perspectives ?: return@buildList
    for (voice in analysis.voices) {
        val passage = cite(voice.ref) ?: continue
        if (voice.mode == VoiceMode.MENTION || voice.name.isBlank() || passage.text.perspectiveSelection(voice.name) == null) continue
        val kind = if (voice.mode == VoiceMode.QUOTE) "Direct quote" else "Paraphrase"
        add(Change(ChangeKind.PERSPECTIVE, listOf(passage), "$kind · ${voice.name}"))
    }
    for (frame in analysis.frames) {
        val passage = cite(frame.ref) ?: continue
        val angle = frame.angle.name.lowercase().replaceFirstChar { it.uppercase() }
        add(Change(ChangeKind.PERSPECTIVE, listOf(passage), "$angle framing"))
    }
}
