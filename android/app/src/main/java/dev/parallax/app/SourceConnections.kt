package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

internal enum class ConnectionKind { CITATION, SHARED_CREDIT, WORDING }

/** A citation has evidence in the citing report only. Never infer a passage in the cited report. */
internal data class SourceConnection(
    val kind: ConnectionKind,
    val first: Article,
    val firstPassage: String,
    val second: Article,
    val secondPassage: String? = null,
    val agency: String? = null,
)

private val agencies = mapOf(
    "Reuters" to listOf("Reuters"),
    "Associated Press" to listOf("Associated Press", "AP"),
    "Agence France-Presse" to listOf("Agence France-Presse", "AFP"),
    "Agência Brasil" to listOf("Agência Brasil"),
    "Lusa" to listOf("Lusa", "Agência Lusa"),
    "EFE" to listOf("EFE", "Agência EFE"),
)

// Live publisher IDs are domains. Only use known brand aliases, never an arbitrary
// domain stem (e.g. "time" or "people") or a substring of a publisher's name.
private val brands = mapOf(
    "reuters.com" to "Reuters", "apnews.com" to "Associated Press", "afp.com" to "Agence France-Presse",
    "bbc.com" to "BBC", "cnn.com" to "CNN", "nytimes.com" to "New York Times",
    "theguardian.com" to "Guardian", "washingtonpost.com" to "Washington Post",
    "lusa.pt" to "Lusa", "efe.com" to "EFE", "uol.com.br" to "UOL",
)

private fun publisherNames(publisher: String): List<String> {
    val brand = brands[publisher.lowercase()] ?: publisher
    return (listOf(publisher) + agencies[brand].orEmpty() + brand)
        .filter { it.length >= 3 || it == "AP" }.distinct()
}

private fun creditPattern(names: List<String>, wire: Boolean = false): Regex {
    val name = names.joinToString("|") { Regex.escape(it) }
    val credit = """(?:according to|(?:first )?reported by|citing|segundo|de acordo com|conforme|com informações d[aeo]|informou)"""
    val verb = """(?:reports(?! (?:are|were|have|had)\b)|reported|informou|noticiou|apurou|relatou|divulgou)"""
    val outlet = """(?:(?:the|a|o|agência|a agência|o jornal) )?(?:$name)"""
    val byline = if (wire) """|^(?:by|por|da) (?:$name)(?=$|[,.:]| [-–—])|\((?:$name)\)\s*[-–—]""" else ""
    return Regex(
        """(?<!not )(?<!never )(?<!não )\b$credit $outlet(?=$|[,;:!?]|\.(?:\s|$))""" +
            """|(?:^|[,;:–—] )$outlet (?:first )?$verb\b$byline""",
        RegexOption.IGNORE_CASE
    )
}

private val wireCredits = agencies.mapValues { creditPattern(it.value, wire = true) }
private val word = Regex("""[\p{L}\p{N}]+""")
private val boilerplate = Regex(
    """["“”«»]|\b(?:newsletter|subscribe|sign up|privacy policy|cookies|copyright|all rights reserved|""" +
        """assine|cadastre|inscreva|política de privacidade|todos os direitos reservados)\b""",
    RegexOption.IGNORE_CASE
)

// Keep sentence boundaries, numbers and word order. Skip quotes, boilerplate and
// repetitive phrases so a name, slogan or short statement alone won't trigger a match.
private fun sharedPhrases(sentences: List<String>): Map<List<String>, String> = buildMap {
    for (sentence in sentences) {
        if (boilerplate.containsMatchIn(sentence)) continue
        val words = word.findAll(sentence.lowercase()).map { it.value }
        for (phrase in words.windowed(14)) {
            if (phrase.filter { it.length >= 4 && it.any(Char::isLetter) }.distinct().size >= 7) {
                putIfAbsent(phrase, sentence)
            }
        }
    }
}

private class Report(val article: Article) {
    val sentences = article.reviewedSentences().filter { it.isNotBlank() && it.length <= 1200 }
    private val credit = publisherNames(article.publisher).takeIf { it.isNotEmpty() }?.let { creditPattern(it) }
    val wires = wireCredits.mapValues { (_, pattern) -> sentences.firstOrNull(pattern::containsMatchIn) }
    val phrases = sharedPhrases(sentences)

    fun citationOf(other: Report): SourceConnection? {
        val pattern = other.credit ?: return null
        val sentence = sentences.firstOrNull(pattern::containsMatchIn) ?: return null
        return SourceConnection(ConnectionKind.CITATION, article, sentence, other.article)
    }
}

/** One example per direction, shared agency and wording match for each pair. */
internal fun Story.sourceConnections(): List<SourceConnection> = buildList {
    val reports = (listOf(seed) + sources.take(8))
        .filter { !it.restricted && it.publisher.isNotBlank() && it.publisher.length <= 253 }
        .distinctBy { it.publisher.trim().lowercase() }
        .map(::Report).filter { it.sentences.isNotEmpty() }
    for ((index, first) in reports.withIndex()) {
        for (second in reports.drop(index + 1)) {
            first.citationOf(second)?.let(::add)
            second.citationOf(first)?.let(::add)
            for ((agency, passage) in first.wires) {
                if (passage == null) continue
                val other = second.wires[agency] ?: continue
                add(SourceConnection(ConnectionKind.SHARED_CREDIT, first.article, passage, second.article, other, agency))
            }
            for ((phrase, passage) in first.phrases) {
                val other = second.phrases[phrase] ?: continue
                add(SourceConnection(ConnectionKind.WORDING, first.article, passage, second.article, other))
                break
            }
        }
    }
}
