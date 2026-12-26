package dev.parallax.app

// Free of Android imports: the desk build compiles this file too.
data class Article(val url: String, val title: String, val publisher: String, val publishedAt: String, val sentences: List<String>, val pasted: Boolean = false,
    val restricted: Boolean = false, val description: String? = null, val pageNumbers: List<Int>? = null, val postAuthor: String? = null)
internal fun Article.pageLabel(sentenceIndex: Int): String? =
    pageNumbers?.getOrNull(sentenceIndex)?.takeIf { it > 0 }?.let { "Page $it" }
