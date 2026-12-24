package dev.parallax.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EvidenceQualityTest {
    private fun article(name: String, vararg sentences: String) =
        Article("https://$name.example/report", "News", name, "", sentences.toList())

    private fun story(text: String, vararg matches: String): Story {
        val reports = matches.mapIndexed { i, line -> article("report$i", line) }
        val claim = Claim(1, reports.indices.map { Evidence(it, 0, Relation.AGREES) })
        return Story(article("seed", "Intro", text), reports, listOf(claim))
    }

    @Test fun sampleResolutionIsCountedOnceWithItsExactRelationAndPassage() {
        val sample = edition(File("src/main/assets/edition.json").readText())
        val rows = sample.evidenceQuality()
        assertEquals(listOf("Primary record differs", "Primary record adds context", "Primary record adds context"),
            sample.evidenceLabels().values.toList())
        assertEquals(listOf(3, 3, 2), rows.map { it.matches.size })
        rows.forEachIndexed { i, row ->
            val record = row.matches.single { it.primary != null }
            assertEquals(sample.sources.last().sentences[i], record.text)
            assertTrue(row.corroboration.isEmpty())
            assertEquals(1, row.supporting.size)
        }
        val gaps = rows.first().gaps()
        assertTrue(gaps.any { it.title == "Conflicting evidence" && "Council resolution" in it.guidance })
        assertTrue(gaps.any { it.title == "Perspective worth seeking" && "Harbor Transit" in it.guidance })
        assertTrue(gaps.none { it.title == "Figures to verify" })
        assertTrue(rows[1].gaps().any { it.title == "What does the figure mean?" })
        assertTrue("Harbor Press Group" in rows[1].ownershipNote.orEmpty())
    }

    @Test fun paywallsMalformedReferencesAndLeadsCannotSupplySupport() {
        val source = article("source", "Costs will rise 15%.")
        val match = DocumentMatch(1, 0, Relation.AGREES)
        val record = PrimaryRecord(source, RecordKind.FINANCIAL, listOf(match))
        val broken = listOf(
            record.copy(matches = listOf(match, match)),
            record.copy(matches = listOf(match.copy(sentenceIndex = 42))),
            record.copy(matches = listOf(match.copy(relation = Relation.NOT_FOUND))),
            record.copy(article = source.copy(restricted = true)),
            record.copy(matches = listOf(match.copy(claimIndex = 0)))
        )
        val baseline = story("Costs will rise 15%.")
        val evidence = listOf(Evidence(0, 0, Relation.AGREES), Evidence(0, 1, Relation.DISAGREES),
            Evidence(1, 0, Relation.AGREES), Evidence(2, 80, Relation.AGREES), Evidence(3, 0, Relation.AGREES))
        val damaged = baseline.copy(
            sources = listOf(source, source.copy(restricted = true), article("other", *Array(81) { "15%" })),
            claims = listOf(Claim(1, evidence), Claim(12, emptyList())),
            documents = DocumentResearch(broken, listOf(SourceLead(source.url, source.sentences.single())))
        )
        val row = damaged.evidenceQuality().single()
        assertTrue(row.matches.isEmpty())
        assertEquals(mapOf(1 to "No supporting match"), damaged.evidenceLabels())
        assertTrue(row.gaps().any { it.title == "Figures to verify" && "15%" in it.guidance })
        assertTrue(damaged.copy(seed = damaged.seed.copy(restricted = true)).evidenceQuality().isEmpty())
        val found = damaged.copy(documents = DocumentResearch(listOf(record), emptyList()))
        assertEquals("Primary record agrees", found.evidenceLabels()[1])
        assertTrue(found.evidenceQuality().single().gaps().none { it.title == "Figures to verify" })
    }

    @Test fun onlyDistinctNamedObservationsCanShowSeparateAttribution() {
        val ana = "Ana Silva disse: «Vi o ônibus parar no cruzamento»."
        val cass = "“I watched the bus stop by the crossing,” said Cass King."
        val source = story("The bus stopped.", ana, cass)
        val row = source.evidenceQuality().single()
        assertEquals(listOf("Ana Silva", "Cass King"), row.corroboration)
        assertEquals("Vi o ônibus parar no cruzamento", row.matches.first().testimony)
        assertEquals("Direct testimony", story(ana).evidenceLabels()[1])

        val sharedCredit = source.sources.map { it.copy(sentences = it.sentences + "According to Reuters, the bus stopped.") }
        val owner = PublisherFinding(PublisherField.OWNER, "Example", "Owned by Example", "https://example.org", "", null)
        val profiles = source.sources.map { PublisherProfile(it.publisher, listOf(owner)) }
        val shared = "Local police recorded the exact time when the bus came to a stop near the intersection."
        val duplicates = source.sources.map { it.copy(sentences = it.sentences + shared) }
        val cases = listOf(
            story("The bus stopped.", ana, ana.replace("Ana Silva", "Cass King")),
            story("The bus stopped.", ana, cass.replace("Cass King", "Ana Silva")),
            story("The bus stopped.", ana, "Cass King said the bus stopped."),
            story("The bus stopped.", ana, "The Witness said, “I saw a bus stop.”"),
            story("The bus stopped.", "The bus stopped.", "It stopped at the crossing."),
            source.copy(sources = sharedCredit), source.copy(sources = duplicates), source.copy(profiles = profiles),
            source.copy(claims = listOf(Claim(1, listOf(Evidence(0, 0, Relation.AGREES), Evidence(1, 0, Relation.QUALIFIES)))))
        )
        cases.forEach { assertTrue(it.evidenceQuality().single().corroboration.isEmpty()) }
    }

    @Test fun attributionUsesThisSentenceAndRejectsOrphanQuotesAndAnonymousDonations() {
        val text = "Ana Silva, who led the review, called the incident “serious”."
        val voices = listOf(VoiceFinding("Ana Silva", VoiceMode.QUOTE, PassageRef(0, 1)),
            VoiceFinding("Ana Silva", VoiceMode.MENTION, PassageRef(0, 0)))
        val row = story("The incident was serious.", text).copy(
            perspectives = Perspectives(emptyList(), emptyList(), voices, emptyList())
        ).evidenceQuality().single()
        assertEquals("Secondary reporting", row.label)
        assertNull(row.matches.single().testimony)
        assertTrue(row.gaps().any { "Ana Silva" in it.guidance })
        listOf("An anonymous official said the bus stopped.", "Segundo uma fonte anônima, o ônibus parou.",
            "Fontes não identificadas afirmaram que o ônibus parou.", "An aide spoke on condition of anonymity.").forEach {
            val anonymous = story(it).evidenceQuality().single()
            assertTrue(it, anonymous.original.anonymous)
            assertTrue(anonymous.gaps().any { gap -> gap.title == "Anonymous sourcing" })
        }
        listOf("The anonymous donation was returned.", "A fonte anônima não foi citada.",
            "Ana Silva disse: «Segundo uma fonte anônima, choveu ontem».",
            "The newspaper rules discuss anonymous sources.").forEach {
            assertFalse(it, story(it).evidenceQuality().single().original.anonymous)
        }
    }

    @Test fun unsupportedNumbersRequireAnAgreeingMatchWithTheSameMagnitudeAndUnits() {
        val original = "Em 3 de maio de 2024, a tarifa subiu 2,5% e a obra custou R$ 7 milhões."
        val match = "O crescimento foi de 2,5 por cento, e o total foi R$ 7 mil."
        val story = story(original, match)
        val row = story.evidenceQuality().single()
        val gap = row.gaps().single { it.title == "Figures to verify" }
        assertTrue("R$ 7 milhões" in gap.guidance)
        assertFalse("2,5" in gap.guidance || "2024" in gap.guidance || "3" in gap.guidance)
        assertTrue(row.gaps().any { it.title == "Single-source support" })
        val qualified = story.copy(claims = listOf(Claim(1, listOf(Evidence(0, 0, Relation.QUALIFIES)))))
        assertTrue(qualified.evidenceQuality().single().gaps().any { "2,5%" in it.guidance })
    }
}
