package dev.parallax.app.discovery

import dev.parallax.app.Article
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.text.BreakIterator
import java.util.Locale

internal object ArticleText {
    private val spaces = Regex("\\s+")
    private val blocked = Regex(
        """\b((subscribe( now)?|sign in|log in) to ((continue|keep) reading|read (the (full|rest of the)|this) (article|story))""" +
            """|(?<!no )subscription (is )?required|(only (available )?to |exclusive(ly)? (for|to) )subscribers""" +
            """|subscribers only|subscriber-only (article|story)|assine para (continuar|ler)|exclusivo para assinantes)\b""",
        RegexOption.IGNORE_CASE
    )
    private val accessTitle = Regex("""^(access denied|forbidden|sign in|log in|subscribe|assine|entrar|faça login|acesso negado)(\s*[|\-–—].*)?$""", RegexOption.IGNORE_CASE)

    fun restricted(url: String, title: String = "", date: String = "", description: String? = null): Article {
        val headline = title.trim().takeUnless { accessTitle.matches(it) || blocked.containsMatchIn(it) }.orEmpty()
        return Article(
            PublicWeb.cleanUrl(url).toString(), headline.take(500), PublicWeb.publisher(url),
            date.take(40), emptyList(), restricted = true,
            description = description?.trim()?.takeIf { it.isNotEmpty() && !blocked.containsMatchIn(it) }?.take(500)
        )
    }

    // A generic <time> may describe an event, a related story or a later modification.
    private fun publicationTime(document: Document): String {
        for (selector in listOf("meta[property=article:published_time]", "meta[itemprop=datePublished]",
            "meta[name=pubdate]", "meta[name=publishdate]", "meta[name=date]", "time[itemprop=datePublished][datetime]",
            "time[pubdate][datetime]")) {
            val element = document.selectFirst(selector) ?: continue
            val value = element.attr(if (element.tagName() == "time") "datetime" else "content").trim()
            if (value.isNotEmpty()) return value
        }
        // A Brazilian public portal marks publication and modification separately.
        val stamp = document.select("#plone-document-byline .documentPublished").singleOrNull()
        if (stamp != null && stamp.text().startsWith("Publicado em ")) {
            val value = stamp.select(".value").singleOrNull()?.text().orEmpty()
            val match = Regex("""(\d{2})/(\d{2})/(\d{4})(?: \d{2}h\d{2})?""").matchEntire(value)
            if (match != null) return "${match.groupValues[3]}-${match.groupValues[2]}-${match.groupValues[1]}"
        }
        return ""
    }

    fun extract(url: String, html: String, originalUrl: String = url): Article {
        val document = Jsoup.parse(html, url)
        val paid = document.selectFirst("[itemprop=isAccessibleForFree][content=false]") != null ||
            document.select("script[type=application/ld+json]").any {
                Regex("\"isAccessibleForFree\"\\s*:\\s*(false|\"false\")", RegexOption.IGNORE_CASE).containsMatchIn(it.data())
            }
        document.select("style, noscript, iframe, svg, [hidden], [aria-hidden=true], [style*=display:none], [style*=display: none]").remove()
        val title = document.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: document.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() } ?: document.title()
        val date = publicationTime(document).ifEmpty { structuredDate(document, url, title) }
        document.select("script").remove()
        document.select("nav, footer, [role=navigation]").remove()
        if (paid || accessTitle.matches(title.trim()) || blocked.containsMatchIn(document.body().text()) || blocked.containsMatchIn(title)) {
            val description = document.selectFirst("meta[property=og:description]")?.attr("content")?.takeIf { it.isNotBlank() }
                ?: document.selectFirst("meta[name=description]")?.attr("content")
            // An access redirect may point to a shared sign-in page rather than this article.
            return restricted(originalUrl, title, date, description)
        }
        document.select("header, aside, form, button").remove()
        val containers = document.select("[itemprop=articleBody], article, main, [role=main], .article-body, .story-body, .content-text, .mc-article-body, .c-news__body, .materia-conteudo")
        val candidates = containers.ifEmpty { listOf(document.body()) }
        val paragraphs = candidates.map { container ->
            container.select("p").filterNot { p -> p.selectFirst("a")?.text() == p.text() }.map { it.text().replace(spaces, " ").trim() }
                .filter { it.isNotBlank() }.distinct()
        }.maxByOrNull { parts -> parts.sumOf { it.length } } ?: emptyList()
        if (title.isBlank() || paragraphs.sumOf { it.length } < 240)
            throw IOException("Not enough readable article text. This page may need JavaScript or publisher access.")
        val sentences = paragraphs.flatMap(::sentences).take(160).takeWhileBudget(24_000)
        if (sentences.size < 3) throw IOException("Not enough article sentences to compare.")
        return Article(PublicWeb.cleanUrl(url).toString(), title.take(500), PublicWeb.publisher(url), date.take(40), sentences)
    }

    fun pasted(url: String, headline: String, body: String): Article {
        val link = PublicWeb.cleanUrl(url).toString()
        val parts = body.take(24_000).lineSequence().map { it.replace(spaces, " ").trim() }
            .filter(String::isNotEmpty).flatMap { sentences(it) }.take(160).toList()
        if (headline.isBlank() || parts.size < 3 || parts.sumOf { it.length } < 240)
            throw IOException("Include a headline and at least three sentences totaling 240 characters.")
        return Article(link, headline.trim().take(500), PublicWeb.publisher(link), "", parts, pasted = true)
    }

    // BreakIterator can split "Dr. J. K. O’Neill" and "U.S. Department" at every dot.
    private val namePrefix = Regex("""(?:^|\s)(?:Dr|Dra|Mr|Mrs|Ms|Sr|Sra|Prof|\p{Lu})\.$""")
    private val agencyPrefix = Regex("""(?:U\.S\.|U\.K\.)\s+(?:Department|Supreme|Bank|Ministry|Court|Embassy)\b""")

    private fun continuesName(text: String, end: Int): Boolean {
        if (end == text.length || !text[end].isUpperCase()) return false
        val before = text.substring(maxOf(0, end - 12), end).trimEnd()
        if (!before.endsWith('.')) return false
        return namePrefix.containsMatchIn(before) ||
            agencyPrefix.containsMatchIn(before + " " + text.substring(end, minOf(text.length, end + 12)))
    }

    internal fun sentences(text: String): List<String> {
        val iterator = BreakIterator.getSentenceInstance(Locale.ROOT)
        iterator.setText(text)
        val result = mutableListOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            if (!continuesName(text, end)) {
                val sentence = text.substring(start, end).trim()
                if (sentence.isNotEmpty()) result.add(sentence)
                start = end
            }
            end = iterator.next()
        }
        return result
    }

    fun reprint(first: Article, second: Article): Boolean {
        if (first.restricted || second.restricted) return false
        fun shingles(article: Article): Set<String> = article.sentences.joinToString(" ").lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+" )).filter { it.isNotEmpty() }.windowed(5).map { it.joinToString(" ") }.toSet()
        val a = shingles(first)
        val b = shingles(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a.intersect(b).size.toDouble() / minOf(a.size, b.size) > 0.72
    }
}

internal fun List<String>.takeWhileBudget(budget: Int): List<String> {
    var size = 0
    return takeWhile { size += it.length; size <= budget }
}
