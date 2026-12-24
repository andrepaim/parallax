package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

private data class ClaimMatch(val original: PassageRef, val source: PassageRef, val relation: Relation)

private fun Story.claimMatches(): List<ClaimMatch> = buildList {
    for (claim in claims) {
        val original = PassageRef(-1, claim.sentenceIndex)
        if (claim.sentenceIndex < 0 || passage(original) == null) continue
        for (item in claim.evidence) {
            val index = item.sentenceIndex ?: continue
            if (index < 0 || item.articleIndex !in sources.indices || !item.relation.acceptsReference(index)) continue
            if (claim.evidence.count { it.articleIndex == item.articleIndex } != 1) continue
            val source = PassageRef(item.articleIndex, index)
            if (passage(source) != null) add(ClaimMatch(original, source, item.relation))
        }
    }
}

/** Use named pairs for claim comparisons. Another report may take a different position. */
internal fun Story.perspectiveSummary(): List<PerspectiveInsight> {
    val findings = perspectives ?: return emptyList()
    val reports = perspectiveArticles().associate { it.index to it.value }
    if (reports.size < 2) return emptyList()
    fun publisher(ref: PassageRef) = reports.getValue(ref.articleIndex).publisher.ifBlank {
        "Report ${reports.keys.indexOf(ref.articleIndex) + 1}"
    }
    fun ClaimMatch.insight(title: String, verb: String): PerspectiveInsight {
        val claim = passage(original).orEmpty()
        val example = if (claim.length <= 180) "\n“$claim”" else ""
        return PerspectiveInsight(title, "${publisher(source)} $verb this claim from ${publisher(original)}.$example",
            listOf(original, source))
    }

    return buildList {
        val matches = claimMatches()
        val difference = matches.firstOrNull { it.relation == Relation.DISAGREES }
            ?: matches.firstOrNull { it.relation == Relation.QUALIFIES }
        val agreements = matches.filter { it.relation == Relation.AGREES }
        val agreement = agreements.firstOrNull { it.original != difference?.original } ?: agreements.firstOrNull()
        agreement?.let { add(it.insight("Common ground", "agrees with")) }
        difference?.let {
            add(it.insight("Differences", if (it.relation == Relation.DISAGREES) "differs from" else "adds context to"))
        }

        val recurring = findings.frames.filter {
            it.angle != Angle.OTHER && it.ref.sentenceIndex >= 0 && passage(it.ref) != null
        }.distinctBy { it.angle to it.ref.articleIndex }.groupBy { it.angle }.maxByOrNull { it.value.size }
        if (recurring != null && recurring.value.size >= 2) {
            val refs = recurring.value.map { it.ref }
            val more = if (refs.size > 2) " See Framing for all examples." else ""
            add(PerspectiveInsight("Prominent angles",
                "The ${recurring.key.name.lowercase()} angle appears in ${refs.size} reviewed reports.$more", refs.takeLast(2)))
        }

        // A sparse response can miss the same name elsewhere. Check the extracts as well.
        val voices = findings.voices.filter {
            it.name.isNotBlank() && it.ref.sentenceIndex >= 0 && it.name in passage(it.ref).orEmpty()
        }
        if (voices.map { it.ref.articleIndex }.toSet() == reports.keys) {
            val voice = voices.firstOrNull { candidate ->
                candidate.mode != VoiceMode.MENTION && reports.none { (index, article) ->
                    index != candidate.ref.articleIndex && (article.title.contains(candidate.name, ignoreCase = true) ||
                        article.reviewedSentences().any { it.contains(candidate.name, ignoreCase = true) })
                }
            }
            if (voice != null) {
                val verb = if (voice.mode == VoiceMode.QUOTE) "quotes" else "paraphrases"
                add(PerspectiveInsight("Voice in one report",
                    "${publisher(voice.ref)} $verb ${voice.name}. This name appears in one reviewed report.",
                    listOf(voice.ref)))
            }
        }

        val uncertainty = findings.language.firstOrNull {
            (it.wording == Wording.ESTIMATE || it.wording == Wording.SPECULATION) &&
                it.ref.sentenceIndex >= 0 && it.phrase.isNotBlank() && it.phrase in passage(it.ref).orEmpty()
        }
        if (uncertainty != null) {
            val kind = if (uncertainty.wording == Wording.ESTIMATE) "an estimate" else "a possibility"
            add(PerspectiveInsight("Uncertainty",
                "“${uncertainty.phrase}” signals $kind in ${publisher(uncertainty.ref)}.", listOf(uncertainty.ref)))
        } else {
            matches.firstOrNull { it.relation == Relation.UNCLEAR }?.let {
                add(it.insight("Uncertainty", "may or may not support"))
            }
        }
    }
}
