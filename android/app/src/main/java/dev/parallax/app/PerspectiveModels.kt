package dev.parallax.app

import dev.parallax.app.discovery.reviewedSentences

// Article -1 is the original. Sentence -1 refers to the headline.
data class PassageRef(val articleIndex: Int, val sentenceIndex: Int)
enum class Angle { ECONOMIC, SOCIAL, POLITICAL, ENVIRONMENTAL, LEGAL, HEALTH, SCIENTIFIC, SECURITY, OTHER }
enum class VoiceMode { QUOTE, PARAPHRASE, MENTION }
enum class Wording { ASSERTION, ESTIMATE, ATTRIBUTION, EVALUATION, SPECULATION }

data class HeadlineFocus(val articleIndex: Int, val phrase: String, val angle: Angle)
data class FrameFinding(val angle: Angle, val ref: PassageRef)
data class VoiceFinding(val name: String, val mode: VoiceMode, val ref: PassageRef)
data class LanguageFinding(val phrase: String, val wording: Wording, val ref: PassageRef)
data class Perspectives(
    val headlines: List<HeadlineFocus>,
    val frames: List<FrameFinding>,
    val voices: List<VoiceFinding>,
    val language: List<LanguageFinding>,
)

internal data class PerspectiveInsight(val title: String, val text: String, val references: List<PassageRef>)

private const val MAX_PERSPECTIVE_SOURCES = 8

internal fun Story.perspectiveArticles(): List<IndexedValue<Article>> =
    (listOf(IndexedValue(-1, seed)) + sources.take(MAX_PERSPECTIVE_SOURCES).withIndex()).filter { (_, article) ->
        article.reviewedSentences().any { it.isNotBlank() }
    }

internal fun Story.passage(ref: PassageRef): String? {
    if (ref.articleIndex >= MAX_PERSPECTIVE_SOURCES) return null
    val article = if (ref.articleIndex == -1) seed else sources.getOrNull(ref.articleIndex) ?: return null
    if (article.restricted) return null
    return (if (ref.sentenceIndex == -1) article.title else article.reviewedSentences().getOrNull(ref.sentenceIndex))
        ?.takeIf { it.isNotBlank() }
}

// Resolve the same occurrence when validating model output and highlighting the saved text.
internal fun String.perspectiveSelection(phrase: String): IntRange? {
    if (phrase.isBlank()) return null
    return Regex("""(?<![\p{L}\p{M}\p{N}])${Regex.escape(phrase)}(?![\p{L}\p{M}\p{N}])""").find(this)?.range
}
