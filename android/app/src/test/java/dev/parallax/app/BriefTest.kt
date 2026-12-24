package dev.parallax.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BriefTest {
    private val seed = Article("https://press.example/story?token=PRIVATE#secret", "Town budget", "Press", "2025-04-01",
        listOf("The city will spend R$ 2 million."))
    private val report = Article("https://report.example/facts", "Final vote", "Journal", "2025-03-30",
        listOf("The vote passed.", "Approved funding totals R$ 2 million."))
    private val document = Article("https://city.example/vote", "Resolution", "Council", "2025-03-31",
        listOf("The final amount is unknown.", "The resolution sets a spending cap."))
    private val claim = Claim(0, listOf(Evidence(0, 1, Relation.AGREES)))
    private val record = PrimaryRecord(document, RecordKind.LEGISLATION, listOf(DocumentMatch(0, 1, Relation.QUALIFIES)))
    private val story = Story(seed, listOf(report), listOf(claim), summary = "PRIVATE", notes = listOf("PRIVATE"),
        documents = DocumentResearch(listOf(record), listOf(SourceLead("https://city.example/PRIVATE", "PRIVATE"))))

    @Test fun previewAndMarkdownUseOnlySelectedPassagesWithStableCitations() {
        val quick = Story(seed.copy(url = "https://other.example/story", publisher = "Daily", publishedAt = "2025-99-99",
            sentences = listOf("Bus fares increased.")))
        val brief = researchBrief("Transit", listOf(story, quick), false)
        val md = brief.markdown()
        assertEquals(7, brief.sections.size)
        assertEquals(2, brief.sections.first().entries.size)
        assertTrue("Bus fares increased." in md)
        assertTrue("Approved funding totals" in md)
        assertTrue("The resolution sets a spending cap." in md)
        assertFalse("The vote passed." in md)
        assertFalse("PRIVATE" in md || "secret" in md || "99-99" in md)
        assertTrue("<https://press.example/story>" in md)
        assertTrue("With added context" in md)
        assertEquals(listOf("Final vote", "Resolution", "Town budget"),
            brief.sections.single { it.heading == "Publication timeline" }.entries.map { it.text })
        assertEquals(4, brief.sections.last().entries.size)
        assertEquals(2, brief.sections.single { it.heading == "Open questions" }.entries.size)
    }

    @Test fun brokenOrRestrictedEvidenceCannotSupplyAFinding() {
        val invalid = story.copy(claims = listOf(claim.copy(evidence = claim.evidence + claim.evidence)),
            documents = DocumentResearch(listOf(record.copy(matches = listOf(DocumentMatch(0, 44, Relation.AGREES)))), emptyList()))
        val restricted = story.copy(seed = seed.copy(restricted = true), overviewEvidence = listOf(Detail(0, 0)))
        val md = researchBrief("Budget", listOf(invalid, restricted), false).markdown()
        assertTrue("No matching passage" in md)
        assertFalse("Approved funding" in md)
        assertTrue("Original text unavailable" in md)
        assertTrue("The vote passed." in md)
        assertFalse("spending cap" in md)
        assertFalse("The city will spend" in researchBrief("Budget", listOf(restricted), false).markdown())
    }

    @Test fun importsCiteThePageAndNeverSupplyVerifiedSupport() {
        val pdf = document.copy(url = "", title = "PRIVATE.pdf", publisher = "/storage/PRIVATE", pageNumbers = listOf(1, 4))
        fun brief(matches: List<DocumentMatch>): String {
            val local = PrimaryRecord(pdf, RecordKind.IMPORTED_PDF, matches)
            return researchBrief("Ônibus", listOf(Story(seed, documents = DocumentResearch(listOf(local), emptyList()))), true).markdown()
        }
        val md = brief(listOf(DocumentMatch(0, 1, Relation.AGREES)))
        assertTrue("Página 4" in md && "Origem não verificada" in md)
        assertTrue("Nenhum trecho correspondente" in md && "The resolution sets a spending cap." in md)
        assertFalse("PRIVATE" in md || "The final amount" in md)
        val unmatched = brief(emptyList())
        assertTrue("Página 1" in unmatched && "The final amount" in unmatched)
    }

    @Test fun untrustedTextCannotInjectMarkdownLinksOrExposeLocalPaths() {
        val dangerous = listOf("file:///sdcard/PRIVATE", "content://docs/PRIVATE", "https://127.0.0.1/PRIVATE",
            "https://user:PRIVATE@press.example/", "https://press.example/token/PRIVATE", "https://host.local/PRIVATE")
        val stories = dangerous.map { url ->
            Story(seed.copy(url = url, title = "![logo](https://example.com/PRIVATE) <script>",
                sentences = listOf("A [link](content://PRIVATE) /data/user/PRIVATE contact@example.com.")))
        }
        val md = researchBrief("file:///PRIVATE", stories, false).markdown()
        assertFalse("PRIVATE" in md || "https:" in md || "<script>" in md || "contact@" in md)
        assertFalse("![" in md || "](" in md)
        assertTrue("Pasted text" in researchBrief("Test", listOf(Story(seed.copy(pasted = true))), false).markdown())
    }

    @Test fun postAttributionNeverGeneratesALinkForPastedText() {
        val post = seed.copy(postAuthor = "@cidade", url = "https://x.com/cidade/status/1234?s=PRIVATE")
        val live = researchBrief("Transit", listOf(Story(post)), false).markdown()
        assertTrue("X post · @cidade" in live && "Public embed" in live)
        assertTrue("<https://x.com/cidade/status/1234>" in live && "PRIVATE" !in live)
        val offline = researchBrief("Transit", listOf(Story(post.copy(pasted = true))), false).markdown()
        assertTrue("Pasted X post" in offline && "Attribution unverified" in offline && "https://" !in offline)
        val unavailable = post.copy(restricted = true, title = "", sentences = emptyList())
        val redacted = researchBrief("Transit", listOf(Story(unavailable)), false).markdown()
        assertTrue("X post unavailable" in redacted && "cidade" !in redacted)
    }

    @Test fun demoKeepsItsFictionLabelAndDatedResolution() {
        val demo = edition(File("src/main/assets/edition.json").readText())
        val preview = researchBrief(demo.seed.title, listOf(demo), false)
        val md = preview.markdown()
        assertTrue("fictional example" in md && "2025-06-09" in md)
        assertTrue("Another report differs" in md && "Adds context" in md)
        assertTrue(preview.sections.last().entries.all { it.link == null })
        assertEquals(4, preview.sections.last().entries.size)
    }
}
