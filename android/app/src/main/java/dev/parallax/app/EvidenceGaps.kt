package dev.parallax.app

internal data class EvidenceGap(val title: String, val guidance: String)

private val figures = Regex(
    """(?<![\p{L}\p{N}])(?:(?:R\$|US\$|[$€£])\s*)?[-−+]?\d+(?:[.,]\d+)*+""" +
        """(?:\s*(?:%|(?:percent|por cento|thousand|millions?|billions?|mil|milhão|milhões|bilhão|bilhões|euros?|reais)\b))?(?![\p{L}\p{N}])""",
    RegexOption.IGNORE_CASE
)
private val date = Regex(
    """\b(?:\d{4}-\d\d-\d\d|\d{1,2}/\d{1,2}(?:/\d{2,4})?|""" +
        """(?:January|February|March|April|May|June|July|August|September|October|November|December) \d{1,2}|""" +
        """\d{1,2} de (?:janeiro|fevereiro|março|abril|maio|junho|julho|agosto|setembro|outubro|novembro|dezembro))\b""",
    RegexOption.IGNORE_CASE
)

private fun numbers(text: String) = figures.findAll(date.replace(text, " ")).map { it.value.trim() }
    .filterNot { it.length == 4 && it.toIntOrNull() in 1900..2099 }
    .associateBy { it.lowercase().replace(" ", "").replace("porcento", "%").replace("percent", "%") }

internal fun EvidenceQuality.gaps(): List<EvidenceGap> = buildList {
    if (disputed.isNotEmpty()) {
        val publishers = disputed.joinToString { it.article.publisher }
        add(EvidenceGap("Conflicting evidence",
            "Compare the original with $publishers. Check whether they describe the same dates and scope in the full record."))
    }
    when {
        supporting.isEmpty() -> add(EvidenceGap("No supporting match",
            "No other saved passage supports the claim as written. Look for a dated original statement or a firsthand account."))
        supporting.size == 1 -> add(EvidenceGap("Single-source support",
            "Only ${supporting.single().article.publisher} agrees in these matches. Check whether a separate record or witness confirms it."))
        corroboration.isEmpty() -> add(EvidenceGap("Independence unclear",
            "Several passages agree. Trace their citations and agency credits to see whether they rely on the same account."))
    }
    val stated = numbers(original.text)
    val unmatched = stated.toMutableMap()
    for (match in supporting) unmatched.keys.removeAll(numbers(match.text).keys)
    if (unmatched.isNotEmpty()) {
        val values = unmatched.values.joinToString()
        add(EvidenceGap("Figures to verify",
            "No agreeing passage repeats $values in this form. Check the source data, units and time period. Formats can differ."))
    } else if (stated.isNotEmpty() && supporting.none { it.primary != null }) {
        val qualified = matches.firstOrNull {
            it.primary != null && it.relation == Relation.QUALIFIES && numbers(it.text).keys.any(stated::containsKey)
        }
        if (qualified != null) add(EvidenceGap("What does the figure mean?",
            "${qualified.article.publisher} repeats a figure but qualifies the claim. Check whether the number is a limit, a target, a forecast or an observed result."))
    }
    val passages = listOf(original) + matches
    val unnamed = passages.filter { it.anonymous }.joinToString { it.article.publisher.ifBlank { "a saved passage" } }
    if (unnamed.isNotBlank()) add(EvidenceGap("Anonymous sourcing",
        "An unnamed source appears in $unnamed. Look for an on-record statement or documentation of what the source describes."))
    val mentioned = passages.firstNotNullOfOrNull { it.mention }
    if (mentioned != null && passages.none { it.speaker == mentioned }) {
        add(EvidenceGap("Perspective worth seeking",
            "These passages mention $mentioned. Look for a direct response from $mentioned about this claim."))
    } else if (passages.none { it.testimony != null }) {
        add(EvidenceGap("Perspective worth seeking",
            "These checks found no named quotation in the matched text. What do people directly affected say about this claim?"))
    }
}
