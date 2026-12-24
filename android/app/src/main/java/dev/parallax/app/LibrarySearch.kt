package dev.parallax.app

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.LocalDate

enum class EvidenceFilter(val label: String) {
    ANY("Any evidence"), PRIMARY("Primary record"), PDF("Imported PDF"), DISPUTED("Differs"),
    QUALIFIED("Adds context"), DIRECT("Direct testimony"), ANONYMOUS("Anonymous sourcing"), UNSUPPORTED("No support")
}

data class LibraryQuery(
    val text: String, val shelf: Long? = null, val publisher: String = "", val language: String = "",
    val from: String = "", val until: String = "", val evidence: EvidenceFilter = EvidenceFilter.ANY,
    val limit: Int = 60
) {
    fun dateError(): String? = when {
        listOf(from, until).any { it.isNotBlank() && (it.length != 10 || runCatching { LocalDate.parse(it) }.isFailure) } ->
            "Enter dates as YYYY-MM-DD."
        from.isNotBlank() && until.isNotBlank() && from > until -> "Start date must come before the end date."
        else -> null
    }
}

data class LibraryHit(
    val storyUrl: String, val storyTitle: String, val sourceTitle: String, val publisher: String,
    val date: String?, val savedAt: Long?, val older: Boolean, val kind: String,
    val text: String, val sourceUrl: String, val before: String?, val after: String?, val page: String?
)
data class LibraryResults(val query: LibraryQuery, val hits: List<LibraryHit>, val more: Boolean)

private val tokens = Regex("[\\p{L}\\p{N}]+")
private val pt = setOf("o","os","e","as","do","dos","da","das","com","em","uma","um","que","na","no","por","para","ao","se","de","foi","como","nao","pela","segundo","pelo","este","esta","sao")
private val en = setOf("the","of","and","for","are","was","is","by","with","will","to","in","said","at","from","have","has","on","it","that","this","they","an","would","its","be","had")
internal fun Article.libraryLanguage(): String {
    val sample = title + " " + if (restricted) "" else sentences.take(12).joinToString(" ").take(3500)
    val words = tokens.findAll(sample.folded()).map { it.value }.toList()
    val score = words.count { it in pt } - words.count { it in en }
    return when {
        score > 0 -> "Português"
        score < 0 -> "English"
        else -> ""
    }
}

private fun EvidenceQuality.accepted(filter: EvidenceFilter) = when (filter) {
    EvidenceFilter.ANY -> true
    EvidenceFilter.PDF -> matches.any { it.primary == RecordKind.IMPORTED_PDF }
    EvidenceFilter.PRIMARY -> matches.any { it.primary != null && it.primary != RecordKind.IMPORTED_PDF }
    EvidenceFilter.DISPUTED -> disputed.isNotEmpty()
    EvidenceFilter.QUALIFIED -> matches.any { it.relation == Relation.QUALIFIES }
    EvidenceFilter.DIRECT -> original.testimony != null || matches.any { it.testimony != null }
    EvidenceFilter.ANONYMOUS -> original.anonymous || matches.any { it.anonymous }
    EvidenceFilter.UNSUPPORTED -> supporting.isEmpty()
}

internal fun Story.searchHits(query: LibraryQuery, mark: ReadingMark, older: Boolean): Sequence<LibraryHit> = sequence {
    if (query.shelf != null && query.shelf !in mark.shelves) return@sequence
    val words = query.text.folded().split(" ").filter(String::isNotEmpty).distinct()
    val filter = query.evidence
    val assessments = if (filter == EvidenceFilter.ANY) emptyList() else evidenceQuality().filter { it.accepted(filter) }
    val claimIds = claims.mapTo(mutableSetOf()) { it.sentenceIndex }
    val documents = documents?.records.orEmpty()
    val articles = (listOf(seed) + documents.map { it.article } + sources).distinctBy { it.reportId() to it.sentences }
    for (article in articles) {
        val record = recordFor(article)
        if (!article.publisher.folded().contains(query.publisher.folded())) continue
        val date = article.publicationDate()
        if (query.from.isNotBlank() && (date == null || date < query.from)) continue
        if (query.until.isNotBlank() && (date == null || date > query.until)) continue
        if (query.language.isNotEmpty() && query.language != article.libraryLanguage()) continue
        val isPdf = record?.kind == RecordKind.IMPORTED_PDF
        val all = filter == EvidenceFilter.ANY || (filter == EvidenceFilter.PDF && isPdf) ||
            (filter == EvidenceFilter.PRIMARY && record != null && !isPdf)
        val eligible = if (all || article === seed) emptySet() else assessments.flatMap { it.matches }
            .filter { it.article.reportId() == article.reportId() }.map { it.text }.toSet()
        val meta = (article.title + " " + article.publisher + " " + mark.tags.joinToString(" ")).folded()
        val remaining = words.filterNot(meta::contains)
        fun hit(index: Int?, text: String, kind: String) = LibraryHit(seed.url, seed.title, article.title,
            article.publisher, date, savedAt, older, kind, text, article.url,
            index?.let { article.sentences.getOrNull(it - 1) }, index?.let { article.sentences.getOrNull(it + 1) },
            index?.let(article::pageLabel))
        val type = when {
            isPdf -> "Imported PDF"
            record != null -> "Primary record"
            article === seed -> "Article"
            else -> "Report"
        }
        if (remaining.isEmpty() && all) {
            yield(hit(null, article.title.ifBlank { article.publisher }, type))
            if (words.isEmpty() || !article.sentences.any { sentence -> words.any { it in sentence.folded() } }) continue
        }
        if (article.restricted) continue
        for ((index, value) in article.sentences.withIndex()) {
            if (value.isBlank()) continue
            if (!all && (if (article === seed) assessments.none { it.sentenceIndex == index } else value !in eligible)) continue
            val folded = value.folded()
            if (!remaining.all(folded::contains) || (all && remaining.isEmpty() && words.none(folded::contains))) continue
            yield(hit(index, value, if (article === seed && index in claimIds) "Claim" else type))
        }
        if (all && filter == EvidenceFilter.ANY && words.isNotEmpty()) {
            for (fact in profileFor(article.publisher)?.findings.orEmpty()) {
                val content = (fact.field.label + " " + fact.passage).folded()
                if (words.all(content::contains)) yield(hit(null, fact.passage, "Publisher · ${fact.field.label}")
                    .copy(sourceTitle = fact.title, sourceUrl = fact.url, date = fact.date))
            }
        }
    }
}

// Stream previous versions individually. Search results keep only the matching passage and context.
internal suspend fun History.searchLibrary(query: LibraryQuery, stories: List<Story>, library: Library): LibraryResults {
    val hits = mutableListOf<LibraryHit>()
    val context = currentCoroutineContext()
    fun collect(story: Story, older: Boolean): Boolean {
        context.ensureActive()
        for (hit in story.searchHits(query, library[story.seed.url], older)) {
            context.ensureActive()
            if (hits.size >= query.limit) return true
            hits.add(hit)
        }
        return false
    }
    var more = stories.any { collect(it, false) }
    if (!more) readableDatabase.rawQuery("SELECT url,body FROM snapshot ORDER BY id DESC", null).use { cursor ->
        while (cursor.moveToNext()) {
            context.ensureActive()
            if (query.shelf != null && query.shelf !in library[cursor.getString(0)].shelves) continue
            if (collect(decodeStory(cursor.getString(1)), true)) { more = true; break }
        }
    }
    return LibraryResults(query, hits, more)
}

internal data class RelatedStory(val story: Story, val terms: List<String>)
internal fun relatedStories(saved: List<Story>, others: List<Story>, library: Library): List<RelatedStory> {
    fun terms(story: Story): Set<String> {
        val article = story.seed
        val words = article.title + " " + if (article.restricted) "" else article.sentences.take(3).joinToString(" ")
        return tokens.findAll(words.folded()).map { it.value }.filter { it.length >= 5 && it !in en && it !in pt }
            .take(60).toSet() + library[article.url].tags.map { it.folded() }
    }
    val sets = saved.map(::terms)
    return others.mapNotNull { story ->
        val candidates = terms(story)
        val overlap = sets.map { it.intersect(candidates) }.maxByOrNull { it.size }.orEmpty()
        if (overlap.size < 2) null else RelatedStory(story, overlap.sortedByDescending { it.length })
    }.sortedByDescending { it.terms.size }.take(4)
}
