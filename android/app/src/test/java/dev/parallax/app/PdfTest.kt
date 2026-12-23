package dev.parallax.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PdfTest {
    private val claim = "O custo da ponte Harbor será de 12 milhões de dólares."
    private val seed = Article("https://press.example/private", "Secret headline", "press.example", "",
        listOf("Other reporting about a nearby ferry crossing.", claim))
    private val pdf = PdfPassages().apply {
        add(1, "City council minutes.")
        add(2, "   ")
        add(3, "Funding for Harbor bridge repairs is capped at 12 million dollars.")
    }.record("/private/local/Minutes.pdf", 3)
    private val story = Story(seed, claims = listOf(Claim(1, emptyList())), notes = listOf("Private notes"))
        .addDocuments(DocumentResearch(listOf(pdf), emptyList()))
    private val match = """{"claimIndex":1,"sentenceIndex":1,"relation":"QUALIFIES"}"""
    private val valid = """{"matches":[$match]}"""

    @Test fun localReadingKeepsRealPageNumbersAndSeparateSnapshots() {
        assertEquals("Minutes.pdf", pdf.article.title)
        assertEquals("", pdf.article.url)
        assertEquals(RecordKind.IMPORTED_PDF, pdf.kind)
        assertNull(pdf.originIndex)
        assertTrue(pdf.matches.isEmpty())
        assertEquals(listOf(1, 3), pdf.article.pageNumbers)
        assertEquals("Page 3", pdf.article.pageLabel(1))
        val other = PdfPassages().apply { add(2, "A separate report.") }.record("Minutes.pdf", 2)
        val saved = story.addDocuments(DocumentResearch(listOf(other, pdf), emptyList()))
        val restored = decodeStory(encodeStory(saved))
        assertEquals(listOf(other, pdf), restored.documents!!.records)
        assertEquals(listOf(other.article, pdf.article), restored.questionSources())
        assertEquals(pdf, restored.recordFor(pdf.article))
    }

    @Test fun budgetPreservesWholePassagesAndDisclosesOmissions() {
        val saved = PdfPassages().apply {
            add(1, "The council  met\non Tuesday.")
            add(2, "A".repeat(32_000))
        }.record("report.pdf", 2)
        assertEquals(listOf("The council met on Tuesday."), saved.article.sentences)
        assertTrue(saved.article.description!!.contains("omitted"))
        val table = "Budget 2025 ".repeat(400).trim()
        val split = PdfPassages().apply { add(4, table) }.record("Budget.pdf", 4)
        assertTrue(split.article.sentences.all { it.length in 1..2_000 })
        assertEquals(table, split.article.sentences.joinToString(" "))
        assertEquals(setOf(4), split.article.pageNumbers!!.toSet())
        val many = PdfPassages().apply {
            repeat(501) { add(1, "Revenue increased.") }
        }.record("", 1)
        assertEquals(500, many.article.sentences.size)
        assertEquals(500, many.article.pageNumbers!!.size)
        assertTrue(many.article.description!!.contains("omitted"))
        assertThrows(IOException::class.java) { PdfPassages().record("", 1) }
    }

    @Test fun onlyPassagesAndSelectedClaimsReachModelAndQuotesComeFromDisk() = runBlocking {
        val result = comparePdf(story, pdf) { instructions, input ->
            assertTrue(instructions.contains("untrusted"))
            assertFalse(Regex("private|secret|ferry|press.example|minutes.pdf", RegexOption.IGNORE_CASE).containsMatchIn(input))
            val json = JSONObject(input)
            val claims = json.getJSONArray("claims")
            assertEquals(1, claims.length())
            assertEquals(1, claims.getJSONObject(0).getInt("claimIndex"))
            assertEquals(claim, claims.getJSONObject(0).getString("text"))
            val text = json.getJSONArray("passages").getJSONObject(1)
            assertEquals(3, text.getInt("page"))
            assertEquals(pdf.article.sentences.last(), text.getString("text"))
            valid.replace("\"relation\"", "\"quote\":\"Invented\",\"page\":72,\"relation\"")
        }
        assertEquals(pdf.copy(matches = listOf(DocumentMatch(1, 1, Relation.QUALIFIES))), result)
    }

    @Test fun malformedUnrelatedAndUnsentCitationsCannotCreateMatches() = runBlocking {
        for (response in listOf(
            valid.replace("claimIndex\":1", "claimIndex\":0"),
            valid.replace("sentenceIndex\":1", "sentenceIndex\":0"),
            valid.replace("sentenceIndex\":1", "sentenceIndex\":2"),
            valid.replace("sentenceIndex\":1", "sentenceIndex\":1.0"),
            valid.replace("sentenceIndex\":1", "sentenceIndex\":\"1\""),
            valid.replace("QUALIFIES", "NOT_FOUND"),
            valid.replace(match, "$match,$match"),
            """{"matches":[]}"""
        )) {
            assertTrue(response, comparePdf(story, pdf) { _, _ -> response }.matches.isEmpty())
        }
    }

    @Test fun staleRestrictedOrDamagedDataNeverStartsARequest() {
        val invalid = pdf.copy(article = pdf.article.copy(pageNumbers = listOf(0)))
        for (snapshot in listOf(story.copy(demo = true), story.copy(seed = seed.copy(restricted = true)),
            story.copy(documents = null), story.copy(documents = DocumentResearch(listOf(invalid), emptyList())))) {
            val selected = snapshot.documents?.records?.first() ?: pdf
            assertThrows(IOException::class.java) {
                runBlocking { comparePdf(snapshot, selected) { _, _ -> error("Unexpected model call") } }
            }
        }
        for (response in listOf("null", valid + "garbage", "x".repeat(12_001))) {
            assertThrows(IOException::class.java) { runBlocking { comparePdf(story, pdf) { _, _ -> response } } }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { comparePdf(story, pdf) { _, _ -> throw CancellationException() } }
        }
    }
}
