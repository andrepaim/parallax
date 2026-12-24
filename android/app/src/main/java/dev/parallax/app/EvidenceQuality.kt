package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

internal data class EvidencePassage(
    val article: Article,
    val text: String,
    val relation: Relation?,
    val primary: RecordKind?,
    val anonymous: Boolean,
    val speaker: String?,
    val testimony: String?,
    val mention: String?,
) {
    val attribution get() = when {
        anonymous -> "Anonymous attribution"
        testimony != null -> "Direct testimony from $speaker"
        speaker != null -> "Secondary reporting · Paraphrase of $speaker"
        primary == RecordKind.IMPORTED_PDF -> "Imported document · Origin unverified"
        primary != null -> "Primary record"
        relation == null -> "No named speaker identified here"
        else -> "Secondary reporting · No named speaker identified here"
    }
}

internal data class EvidenceQuality(
    val sentenceIndex: Int,
    val original: EvidencePassage,
    val matches: List<EvidencePassage>,
    val corroboration: List<String>,
    val ownershipNote: String?,
) {
    val supporting = matches.filter { it.relation == Relation.AGREES }
    val disputed = matches.filter { it.relation == Relation.DISAGREES }
    val label = when {
        disputed.any { it.primary == RecordKind.IMPORTED_PDF } -> "Imported document differs"
        disputed.any { it.primary != null } -> "Primary record differs"
        disputed.isNotEmpty() -> "Conflicting evidence"
        matches.any { it.primary == RecordKind.IMPORTED_PDF && it.relation == Relation.QUALIFIES } -> "Imported document adds context"
        matches.any { it.primary != null && it.relation == Relation.QUALIFIES } -> "Primary record adds context"
        supporting.any { it.primary == RecordKind.IMPORTED_PDF } -> "Imported document agrees"
        supporting.any { it.primary != null } -> "Primary record agrees"
        corroboration.isNotEmpty() -> "Distinct firsthand accounts"
        original.anonymous || supporting.any { it.anonymous } -> "Anonymous attribution"
        original.testimony != null || supporting.any { it.testimony != null } -> "Direct testimony"
        supporting.isNotEmpty() -> "Secondary reporting"
        matches.any { it.relation == Relation.QUALIFIES } -> "Context added elsewhere"
        else -> "No supporting match"
    }
}

// Require a credit. A mention of an anonymous gift or a sourcing policy is insufficient.
private const val unnamed = """(?:(?:anonymous|unnamed|unidentified) (?:sources?|officials?|witness(?:es)?|aides?)|""" +
    """(?:fontes?|autoridades?|testemunhas?) (?:anônimas?|anónimas?|não identificadas?))"""
private const val said = """(?:said|says?|told|confirmed|reported|disse|diz|disseram|dizem|afirmou|afirmaram|informou|informaram)"""
private val anonymousCredit = Regex(
    """(?<!not )(?<!never )(?<!não )\b(?:$unnamed $said|(?:according to|citing|segundo|de acordo com|$said) (?:an? |the |uma? |as )?$unnamed|""" +
        """(?:(?:spoke|speaking|talked|said) on (?:the )?condition of anonymity|asked (?:not to be named|for anonymity)|sob (?:(?:a )?condição de )?anonimato|""" +
        """(?:pediu|pediram) (?:anonimato|para não ser(?:em)? identificad[oa]s?)))\b""",
    RegexOption.IGNORE_CASE
)

private val quotation = Regex("""“[^“”]+”|«[^«»]+»|"[^"]+"|‘[^‘’]+’""")
private const val person = """(\p{Lu}[\p{L}'’.-]+(?: (?:d[aeo] )?\p{Lu}[\p{L}'’.-]+){1,3})"""
private const val speech = """(?i:said|says|testified|recalled|disse|diz|afirmou|declarou|relatou)"""
private val before = Regex("""^$person $speech[,\s:—-]*$""")
private val after = Regex("""^[,\s:—-]*$speech $person(?=$|[.,;:!?])""")
private val afterName = Regex("""^[,\s:—-]*$person $speech(?=$|[.,;:!?])""")
private val firsthand = Regex("""^(?:I (?:saw|counted|watched|measured|witnessed)|(?:eu )?(?:vi|contei|medi|presenciei))\b""",
    RegexOption.IGNORE_CASE)

private fun Story.evidencePassage(
    article: Article, text: String, ref: PassageRef?, relation: Relation?, primary: RecordKind? = null,
): EvidencePassage {
    val voices = perspectives?.voices.orEmpty().filter {
        it.ref == ref && it.name.isNotBlank() && text.perspectiveSelection(it.name) != null
    }
    val anonymous = anonymousCredit.containsMatchIn(quotation.replace(text, " "))
    val quote = quotation.findAll(text).singleOrNull()?.takeIf { it.value.any(Char::isLetter) && !anonymous }
    // Perspectives has already checked local attribution. Also recognize simple, directly
    // attributed quotations without requiring readers to request a separate analysis.
    val direct = quote?.let {
        val prefix = text.substring(0, it.range.first).trimStart()
        val suffix = text.substring(it.range.last + 1)
        voices.singleOrNull { v -> v.mode == VoiceMode.QUOTE }?.name
            ?: before.find(prefix)?.groupValues?.get(1)
            ?: after.find(suffix)?.groupValues?.get(1)?.trimEnd('.')
            ?: afterName.find(suffix)?.groupValues?.get(1)
    }?.takeUnless { it.substringBefore(" ") in setOf("The", "A", "An", "O", "Uma", "Um") }
    return EvidencePassage(article, text, relation, primary, anonymous,
        direct ?: voices.firstOrNull { it.mode == VoiceMode.PARAPHRASE }?.name,
        if (direct != null) quote?.value?.drop(1)?.dropLast(1)?.trim() else null,
        voices.firstOrNull { it.mode == VoiceMode.MENTION }?.name)
}

private val separator = Regex("""[^\p{L}\p{N}]+""")

// Only identify distinct first-person observations. Different domains, bylines,
// document URLs or matching positions alone never establish separate testimony.
private fun Story.distinctAccounts(
    passages: List<EvidencePassage>, connections: Lazy<List<SourceConnection>>,
): List<String> {
    val accounts = passages.filter {
        it.article.publisher.isNotBlank() && it.speaker?.contains(' ') == true &&
            it.testimony != null && firsthand.containsMatchIn(it.testimony) &&
            (it.relation == null || it.relation == Relation.AGREES)
    }
    fun words(value: String) = value.lowercase().split(separator).filter(String::isNotBlank)
    for ((i, a) in accounts.withIndex()) for (b in accounts.drop(i + 1)) {
        val first = a.article.publisher
        val second = b.article.publisher
        if (first.equals(second, true) || sharedOwner(first, second) != null) continue
        val firstName = a.speaker ?: continue
        val secondName = b.speaker ?: continue
        if (words(firstName).any { it in words(secondName) }) continue
        if (words(a.testimony.orEmpty()) == words(b.testimony.orEmpty())) continue
        val publishers = setOf(first, second)
        if (connections.value.any {
                it.first.publisher in publishers && it.second.publisher in publishers ||
                    it.kind == ConnectionKind.CITATION && it.first.publisher in publishers
            }) continue
        return listOf(firstName, secondName)
    }
    return emptyList()
}

internal fun Story.evidenceQuality(): List<EvidenceQuality> {
    val original = seed.reviewedSentences()
    val extracts = sources.map { it.reviewedSentences() }
    val connections = lazy { sourceConnections() }
    return claims.mapNotNull { claim ->
        val index = claim.sentenceIndex
        val text = original.getOrNull(index)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val seedPassage = evidencePassage(seed, text, PassageRef(-1, index), null)
        val records = documentsFor(index).mapNotNull record@{ (record, match) ->
            if (match.relation == Relation.NOT_FOUND || match.relation == Relation.UNCLEAR) return@record null
            evidencePassage(record.article, record.article.sentences[match.sentenceIndex], null, match.relation, record.kind)
        }
        val reports = sources.mapIndexedNotNull { i, article ->
            val cell = article.assessment(i, claim.evidence, extracts[i])
            val passage = cell.passage ?: return@mapIndexedNotNull null
            val evidence = claim.evidence.single { it.articleIndex == i }
            val sentence = evidence.sentenceIndex ?: return@mapIndexedNotNull null
            evidencePassage(article, passage, PassageRef(i, sentence), evidence.relation)
        }
        // A record may already appear in the comparison (including the sample resolution).
        val matches = (records + reports).distinctBy { it.article.reportId() }
            .filter { it.article.reportId() != seed.reportId() }
        val ownershipNote = matches.firstNotNullOfOrNull { match ->
            val publisher = match.article.publisher
            sharedOwner(seed.publisher, publisher)?.let {
                "Saved profiles list $it as owner of both ${seed.publisher} and $publisher. This alone can’t establish how the reporting was done."
            }
        }
        EvidenceQuality(index, seedPassage, matches, distinctAccounts(listOf(seedPassage) + matches, connections), ownershipNote)
    }
}

internal fun Story.evidenceLabels(): Map<Int, String> = evidenceQuality().associate { it.sentenceIndex to it.label }
