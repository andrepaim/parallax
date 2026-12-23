package dev.parallax.app

enum class RecordKind { GOVERNMENT, COURT, LEGISLATION, RESEARCH, FINANCIAL, STATEMENT, INTERVIEW }
data class DocumentMatch(val claimIndex: Int, val sentenceIndex: Int, val relation: Relation)
data class PrimaryRecord(val article: Article, val kind: RecordKind, val matches: List<DocumentMatch>, val originIndex: Int? = null)
data class SourceLead(val url: String, val reason: String)
data class DocumentResearch(val records: List<PrimaryRecord>, val leads: List<SourceLead>)

// claimIndex means the sentence index in the original, like Claim.sentenceIndex.
internal fun Story.documentsFor(claimIndex: Int): List<Pair<PrimaryRecord, DocumentMatch>> =
    documents?.records.orEmpty().mapNotNull { record ->
        val match = record.matches.singleOrNull { it.claimIndex == claimIndex } ?: return@mapNotNull null
        if (record.article.restricted || record.article.sentences.getOrNull(match.sentenceIndex).isNullOrBlank()) null
        else record to match
    }

internal fun Story.withSampleResearch(): Story {
    val resolution = sources[2].copy(publishedAt = "2025-06-09")
    val matches = claims.map { claim ->
        val ref = claim.evidence.single { it.articleIndex == 2 }
        DocumentMatch(claim.sentenceIndex, requireNotNull(ref.sentenceIndex), ref.relation)
    }
    val record = PrimaryRecord(resolution, RecordKind.LEGISLATION, matches)
    return copy(documents = DocumentResearch(listOf(record), emptyList())).withSampleProfiles()
}

internal fun Story.researchPublishers() = (listOf(seed) + sources.take(8))
    .map { it.publisher }.filter(String::isNotBlank).distinct()

// Retain profiles for the same outlets, and only reuse records against the exact original.
internal fun Story.reuseResearch(previous: Story): Story {
    val publishers = researchPublishers()
    return copy(
        profiles = (profiles ?: previous.profiles)?.filter { it.publisher in publishers }?.ifEmpty { null },
        documents = documents ?: previous.documents?.takeIf { seed == previous.seed }
    )
}

internal fun Story.addDocuments(found: DocumentResearch): Story {
    val previous = documents
    val byUrl = previous?.records.orEmpty().associateBy { it.article.url }
    val fresh = found.records.map { record ->
        val prior = byUrl[record.article.url]
        if (prior == null || record.article != prior.article) record else record.copy(
            matches = (record.matches + prior.matches).distinctBy { it.claimIndex }.take(12)
        )
    }
    val records = (fresh + previous?.records.orEmpty()).distinctBy { it.article.url }.take(8)
    val leads = (found.leads + previous?.leads.orEmpty()).distinctBy { it.url }
        .filterNot { lead -> records.any { it.article.url == lead.url } }.take(8)
    return copy(documents = DocumentResearch(records, leads))
}

private fun Article.sameExtract(other: Article) =
    !restricted && !other.restricted && reportId() == other.reportId() &&
        sentences.isNotEmpty() && other.sentences.take(sentences.size) == sentences

// A public record can already be one of the compared sources. Do not count its text twice.
internal fun Story.questionSources(): List<Article> {
    val reports = sources.take(8)
    val additional = documents?.records.orEmpty().map { it.article }.filterNot { record ->
        record.restricted || (reports + seed).any {
            record.sameExtract(it)
        }
    }
    return reports + additional.take(8)
}

internal fun Story.recordFor(article: Article): PrimaryRecord? =
    documents?.records?.firstOrNull { record ->
        record.article.sameExtract(article)
    }
