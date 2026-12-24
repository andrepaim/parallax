package dev.parallax.app

import dev.parallax.app.discovery.PublicWeb
import dev.parallax.app.discovery.reviewedSentences
import java.io.IOException

internal data class BriefEntry(val label: String, val text: String, val link: String? = null)
internal data class BriefSection(val heading: String, val entries: List<BriefEntry>)
internal data class ResearchBrief(val title: String, val scope: String, val sections: List<BriefSection>)

// Links only come from public source metadata. Never turn links embedded in an excerpt into links
// in the export, or pass a picker URI, a private file name or URL credentials through to readers.
private val embeddedAddress = Regex(
    """(?i)(?:\b[a-z][a-z0-9+.-]{0,20}://|file:|content:|mailto:|www\.|//|\b[\w.-]{1,120}\.[a-z]{2,24}[/?#]|[A-Z]:\\|/(?:data|storage|sdcard|home|users|mnt|private|tmp)/|(?<!\S)[^\s@]+@[^\s@]+\.)\S*"""
)
private val whitespace = Regex("""[\p{Z}\p{Cc}\p{Cf}]+""")
private fun String.excerpt(limit: Int = 420): String {
    val value = replace(whitespace, " ").replace(embeddedAddress, "[…]").trim()
    if (value.length <= limit) return value
    val end = value.lastIndexOf(' ', limit).takeIf { it >= limit / 2 }
        ?: if (value[limit].isLowSurrogate()) limit - 1 else limit
    return value.take(end) + "…"
}

private val privatePath = Regex("""(?i)^(?:token|session|share|private|invite|auth|login|access[_-]?token|key|signature)(?:[;=].*)?$|[a-z0-9_]{32,}""")
private fun Article.publicLink(): String? {
    if (restricted || pasted || pageNumbers != null || url.length !in 1..4096) return null
    val clean = try { PublicWeb.cleanUrl(url) } catch (_: IOException) { return null }
    if (clean.pathSegments.any { privatePath.matches(it) || it.any { c -> c in "/?;#@\\" || c.isISOControl() } }) return null
    return clean.newBuilder().query(null).fragment(null).build().toUri().toASCIIString().takeIf { it.length <= 1024 }
}

private data class Match(val article: Article, val text: String, val relation: Relation)
private class Finding(val sentence: String, matches: List<Match>) {
    val support = matches.firstOrNull { it.relation == Relation.AGREES }
    val differences = matches.filter { it.relation == Relation.DISAGREES || it.relation == Relation.QUALIFIES }
    val dispute = matches.firstOrNull { it.relation == Relation.DISAGREES }
    val caveat = matches.firstOrNull { it.relation == Relation.QUALIFIES }
}

// Resolve the saved sentence indices within *this* snapshot. A document can be matched without a
// report comparison. Unverified imports belong in the documents section, never as corroboration.
private fun Story.findings(): List<Finding> {
    if (seed.restricted) return emptyList()
    val original = seed.reviewedSentences()
    val extracts = sources.map { it.reviewedSentences() }
    val indices = claims.map { it.sentenceIndex } + documents?.records.orEmpty().flatMap { it.matches.map(DocumentMatch::claimIndex) }
    return indices.distinct().mapNotNull { index ->
        val text = seed.sentences.getOrNull(index)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val claim = claims.singleOrNull { it.sentenceIndex == index && index in original.indices }
        val records = documentsFor(index).filter { (record, _) -> record.kind != RecordKind.IMPORTED_PDF }
            .map { (record, match) -> Match(record.article, record.article.sentences[match.sentenceIndex], match.relation) }
        val reports = sources.mapIndexedNotNull { i, source ->
            val evidence = claim?.evidence ?: return@mapIndexedNotNull null
            val passage = source.assessment(i, evidence, extracts[i]).passage ?: return@mapIndexedNotNull null
            Match(source, passage, evidence.single { it.articleIndex == i }.relation)
        }
        Finding(text, (records + reports).filter { it.article.reportId() != seed.reportId() }.distinctBy { it.article.reportId() })
    }
}

internal fun researchBrief(name: String, stories: List<Story>, portuguese: Boolean): ResearchBrief {
    fun tr(en: String, pt: String) = if (portuguese) pt else en
    val summary = mutableListOf<BriefEntry>()
    val supported = mutableListOf<BriefEntry>()
    val differences = mutableListOf<BriefEntry>()
    val timeline = mutableListOf<BriefEntry>()
    val records = mutableListOf<BriefEntry>()
    val questions = mutableListOf<BriefEntry>()
    val sources = mutableListOf<BriefEntry>()
    val imported = tr("Imported PDF · Origin unverified", "PDF importado · Origem não verificada")
    fun quote(text: String) = "“${text.excerpt()}”"
    fun Article.credit(): String {
        val author = postAuthor ?: return publisher.excerpt(100)
        if (restricted) return tr("X post unavailable", "Publicação do X indisponível")
        val kind = if (pasted) tr("Pasted X post", "Publicação do X colada") else tr("X post", "Publicação do X")
        return listOfNotNull(kind, author.excerpt(100).takeIf(String::isNotBlank)).joinToString(" · ")
    }

    for (story in stories) {
        val seed = story.seed
        val references = mutableMapOf<Article, String>()
        fun cite(article: Article, pdf: Boolean = false): String = references.getOrPut(article) {
            val id = "[${sources.size + 1}]"
            val publisher = if (pdf) imported else article.credit()
            val date = article.publicationLabel(story.savedAt)
            val title = if (pdf) imported else article.title.excerpt(220).ifBlank {
                if (article.postAuthor != null) publisher else tr("Untitled article", "Artigo sem título")
            }
            val origin = when {
                story.demo -> tr("Fictional example", "Exemplo fictício")
                pdf -> null
                article.postAuthor != null -> when {
                    article.pasted -> tr("Attribution unverified", "Autoria não verificada")
                    article.restricted -> null
                    else -> tr("Public embed", "Publicação pública incorporada")
                }
                article.pasted -> tr("Pasted text", "Texto colado")
                article.restricted -> tr("Headline only", "Apenas título")
                else -> null
            }
            val link = if (story.demo || pdf) null else article.publicLink()
            val metadata = listOfNotNull(publisher.takeUnless { pdf || it.isBlank() || it == title }, origin,
                date ?: tr("Date unavailable", "Data indisponível")).joinToString(" · ")
            sources += BriefEntry("$id $metadata", title, link)
            if (date != null) timeline += BriefEntry("$date · $id", title)
            id
        }
        val ref = cite(seed)
        val byline = "$ref ${seed.credit()}".trim()
        val rows = story.findings()
        val focus = rows.firstOrNull { it.support != null && it.dispute == null && it.caveat == null }
            ?: rows.firstOrNull { it.dispute != null || it.caveat != null }
        val lead = focus?.sentence ?: seed.sentences.firstOrNull { !seed.restricted && it.isNotBlank() }
        val overview = if (lead != null) null else story.overviewEvidence.orEmpty().firstNotNullOfOrNull { detail ->
            val source = story.sources.getOrNull(detail.articleIndex) ?: return@firstNotNullOfOrNull null
            val passage = source.reviewedSentences().getOrNull(detail.sentenceIndex)?.takeIf(String::isNotBlank)
                ?: return@firstNotNullOfOrNull null
            "${cite(source)} ${source.credit()} — ${quote(passage)}"
        }
        val context = focus?.dispute ?: focus?.caveat ?: focus?.support
        fun Match.attribution() = "${cite(article)} ${article.credit()}".trim()
        val credit = context?.attribution()
        val takeaway = when {
            lead == null -> listOfNotNull(tr("Original text unavailable.", "Texto original indisponível."), overview).joinToString(" ")
            context == null -> quote(lead)
            else -> quote(lead) + " " + when (context.relation) {
                Relation.DISAGREES -> tr("$credit differs", "$credit diverge") + " — ${quote(context.text)}"
                Relation.QUALIFIES -> tr("$credit adds context", "$credit acrescenta contexto") + " — ${quote(context.text)}"
                else -> tr("$credit also reports this.", "$credit também relata isso.")
            }
        }
        summary += BriefEntry(byline, takeaway)
        for (row in rows) {
            row.support?.let { other ->
                val caveat = when {
                    row.dispute != null -> tr(" · Another report differs", " · Outro relato diverge")
                    row.caveat != null -> tr(" · With added context", " · Com contexto adicional")
                    else -> ""
                }
                supported += BriefEntry("$byline$caveat", "${quote(row.sentence)} ${other.attribution()} — ${quote(other.text)}")
            }
            for (other in row.differences) {
                val relation = if (other.relation == Relation.DISAGREES) tr("Differs", "Diverge") else tr("Adds context", "Acrescenta contexto")
                differences += BriefEntry("$relation · $byline", "${quote(row.sentence)} ${other.attribution()} — ${quote(other.text)}")
            }
        }
        for (record in story.documents?.records.orEmpty()) {
            val article = record.article
            if (article.restricted) continue
            val pdf = record.kind == RecordKind.IMPORTED_PDF
            val match = record.matches.firstOrNull { m -> !seed.restricted && seed.sentences.getOrNull(m.claimIndex)?.isNotBlank() == true &&
                story.documentsFor(m.claimIndex).any { (r, valid) -> r == record && valid == m } }
            val index = match?.sentenceIndex ?: if (pdf) article.sentences.indexOfFirst(String::isNotBlank) else continue
            val passage = article.sentences.getOrNull(index) ?: continue
            val page = article.pageLabel(index)?.let { if (portuguese) it.replace("Page ", "Página ") else it }
            val label = if (pdf) imported else article.publisher.excerpt(100)
            val source = listOfNotNull("${cite(article, pdf)} $label", page).joinToString(" · ")
            val relation = when (match?.relation) {
                Relation.AGREES -> tr("Agrees with", "Concorda com")
                Relation.DISAGREES -> tr("Differs from", "Diverge de")
                Relation.QUALIFIES -> tr("Adds context to", "Acrescenta contexto a")
                else -> null
            }
            val target = if (relation != null && match != null) " $relation $ref — ${quote(seed.sentences[match.claimIndex])}" else ""
            records += BriefEntry(source, quote(passage) + target)
        }
        val unresolved = rows.firstOrNull { it.dispute != null } ?: rows.firstOrNull { it.support == null || it.caveat != null }
        val question = when {
            unresolved?.dispute != null -> tr("Do the reports refer to the same period and scope?", "Os relatos tratam do mesmo período e abrangência?")
            unresolved?.caveat != null -> tr("Which limits apply to this claim?", "Quais limites se aplicam a essa afirmação?")
            lead == null -> tr("What does the full article say?", "O que diz o artigo completo?")
            rows.none { it.support != null } || unresolved != null -> tr("What independent evidence supports this?", "Que evidência independente confirma isso?")
            else -> tr("Did the sources rely on the same account?", "As fontes se basearam no mesmo relato?")
        }
        val topic = (unresolved?.sentence ?: lead ?: seed.title).takeIf(String::isNotBlank)
        questions += BriefEntry(byline, if (topic == null) question else "$question ${quote(topic)}")
    }
    fun section(heading: String, rows: List<BriefEntry>, empty: String) = BriefSection(heading, rows.ifEmpty { listOf(BriefEntry("", empty)) })
    val scope = buildList {
        if (stories.any { it.demo }) add(tr("Includes a fictional example.", "Inclui um exemplo fictício."))
        if (stories.size == 1) add(tr("One saved story.", "Um artigo salvo."))
        else add(tr("${stories.size} saved stories.", "${stories.size} artigos salvos."))
        add(tr("Selected excerpts. Matches reflect saved assessments. Agreement alone cannot establish independence.",
            "Trechos selecionados. As correspondências refletem análises salvas. A concordância por si só não confirma independência."))
    }.joinToString(" ")
    return ResearchBrief(name.excerpt(220).ifBlank { tr("Research brief", "Relatório de pesquisa") }, scope, listOf(
        BriefSection(tr("Executive summary", "Resumo executivo"), summary),
        section(tr("Supported findings", "Afirmações com respaldo"), supported,
            tr("No matching passage supports a claim in this selection.", "Nenhum trecho correspondente apoia uma afirmação nesta seleção.")),
        section(tr("Differences and added context", "Divergências e contexto adicional"), differences,
            tr("No differences or added context identified in the saved matches.", "Nenhuma divergência ou contexto adicional identificado nas correspondências salvas.")),
        section(tr("Publication timeline", "Cronologia das publicações"), timeline.sortedBy { it.label.substringBefore(" · ") },
            tr("No reliable publication dates available.", "Nenhuma data de publicação confiável disponível.")),
        section(tr("Primary evidence and documents", "Evidências primárias e documentos"), records,
            tr("No readable primary evidence saved.", "Nenhuma evidência primária legível salva.")),
        BriefSection(tr("Open questions", "Questões em aberto"), questions),
        BriefSection(tr("Sources", "Fontes"), sources)
    ))
}

private val markup = Regex("""[\\`*_{}()\[\]<>#|~!]""")
private fun String.plain() = replace(markup) { "\\${it.value}" }

internal fun ResearchBrief.markdown(): String = buildString {
    appendLine("# ${title.plain()}")
    appendLine("\n${scope.plain()}")
    for (section in sections) {
        appendLine("\n## ${section.heading}")
        for (entry in section.entries) {
            appendLine()
            if (entry.label.isNotBlank()) appendLine("**${entry.label.plain()}**  ")
            appendLine(entry.text.plain())
            entry.link?.let { appendLine("\n<$it>") }
        }
    }
}
