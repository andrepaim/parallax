package dev.parallax.app

internal const val MAX_NOTE_LENGTH = 2_000

// Keep personal annotations out of Story, which supplies both model requests and shared briefs.
data class Highlight(val url: String, val index: Int, val quote: String, val note: String = "") {
    // Never attach an older quote to new wording or guess which duplicate sentence moved.
    fun matches(article: Article): Boolean = !article.restricted && article.url == url &&
        quote.isNotBlank() && article.sentences.getOrNull(index) == quote
}

internal data class NotebookEntry(val highlight: Highlight, val story: Story) {
    val current = highlight.matches(story.seed)
    private val searchable = with(story.seed) {
        listOf(title, publisher, postAuthor.orEmpty(), highlight.quote, highlight.note).joinToString(" ").folded()
    }

    fun containsAll(words: List<String>) = words.all { it in searchable }
}

internal fun Library.notebook(history: List<Story>): List<NotebookEntry> {
    val stories = history.associateBy { it.seed.url }
    return highlights.mapNotNull { highlight ->
        stories[highlight.url]?.let { NotebookEntry(highlight, it) }
    }
}
