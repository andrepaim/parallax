package dev.parallax.app

import dev.parallax.app.discovery.Discovery
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CoverageTest {
    private val sample get() = edition(File("src/main/assets/edition.json").readText())
    private val seed = Article("https://seed.example", "Votação", "seed.example", "", listOf(
        "O conselho aprovou a obra.", "A obra começa em julho."
    ))
    private val local = seed.copy(publisher = "local.example", sentences = listOf(
        "The council voted for repairs.", "The bridge will close overnight."
    ))
    private val regional = seed.copy(publisher = "regional.example", sentences = listOf(
        "O conselho aprovou a reforma.", "A ponte fechará à noite apenas aos domingos."
    ))

    @Test fun demoGapsIncludeTheMonthlyCountsAndOnlyExplicitAbsences() {
        val story = sample
        val rows = story.coverageRows()
        assertEquals(4, rows.size)
        for (row in rows) {
            assertEquals(listOf(story.seed) + story.sources, row.cells.map { it.article })
        }
        assertEquals("Which buses are free?", rows.first().label)
        assertEquals(story.seed.sentences.first(), rows.first().cells.first().passage)
        assertEquals(CoverageStatus.DISAGREES, rows.first().cells[2].status)
        assertEquals(CoverageStatus.QUALIFIES, rows[1].cells[3].status)
        assertEquals(listOf(rows[2], rows[3]), rows.filter { it.hasGap })
        assertEquals(CoverageStatus.NOT_FOUND, rows[2].cells[2].status)
        assertNull(rows[2].cells[2].passage)
        val extra = rows.single { it.additional }
        assertEquals("Harbor Transit will publish monthly passenger counts during the trial.", extra.label)
        assertEquals(extra.label, extra.cells[2].passage)
        assertEquals(listOf(CoverageStatus.NOT_FOUND, CoverageStatus.UNASSESSED, CoverageStatus.ORIGINAL,
            CoverageStatus.UNASSESSED), extra.cells.map { it.status })
    }

    @Test fun claimResultsCountOnlyReportsWithAMatchingPassage() {
        val story = sample
        assertEquals(listOf("1 agrees · 2 differ", "1 agrees · 2 add context", "1 agrees · 1 adds context"),
            story.claims.map(story::claimTally))
        val reports = Story(seed, listOf(local, regional))
        fun tally(vararg evidence: Evidence) = reports.claimTally(Claim(0, evidence.toList()))
        assertEquals("2 agree", tally(Evidence(0, 0, Relation.AGREES), Evidence(1, 0, Relation.AGREES)))
        assertEquals("1 differs", tally(Evidence(0, 0, Relation.UNCLEAR), Evidence(1, 0, Relation.DISAGREES)))
        // Gaps, unclear results and broken references never look like agreement.
        for (none in listOf(emptyArray(), arrayOf(Evidence(0, null, Relation.NOT_FOUND), Evidence(1, 0, Relation.UNCLEAR)),
            arrayOf(Evidence(0, 9, Relation.AGREES)))) assertEquals("No matching passages", tally(*none))
    }

    @Test fun legacyJsonRetainsRecordedUncertaintyWithoutAssumingOtherAssessments() {
        val legacy = """{
            "seed":{"url":"","publisher":"Original","publishedAt":"","title":"Old","sentences":["Work starts in July."]},
            "sources":[
                {"url":"","publisher":"A","publishedAt":"","title":"A","sentences":["Work starts in July.","The bridge will close."]},
                {"url":"","publisher":"B","publishedAt":"","title":"B","sentences":["Repairs are approved."]}
            ],
            "claims":[{"sentenceIndex":0,"evidence":[{"articleIndex":0,"sentenceIndex":0,"relation":"AGREES"},
                {"articleIndex":1,"relation":"UNCLEAR"}]}],
            "additions":[{"articleIndex":0,"sentenceIndex":1}],"summary":"","notes":[],"demo":false
        }"""
        val story = decodeStory(legacy)
        val rows = story.coverageRows()
        assertEquals(CoverageStatus.UNCLEAR, rows.first().cells.last().status)
        assertNull(rows.first().cells.last().passage)
        assertEquals(listOf(CoverageStatus.UNASSESSED, CoverageStatus.ORIGINAL, CoverageStatus.UNASSESSED),
            rows.last().cells.map { it.status })
        assertTrue(rows.none { it.hasGap })
        assertEquals(rows, decodeStory(encodeStory(story)).coverageRows())
    }

    @Test fun detailReferencesAreRemappedOnceAndUseSavedWordingAcrossLanguages() {
        val response = """{
            "matches":[
                {"sourceIndex":2,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0},
                {"sourceIndex":1,"exactEvent":false,"independent":true},
                {"sourceIndex":0,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}
            ],
            "claims":[],
            "additions":[{"sourceIndex":0,"sentenceIndex":1,"seedNotFound":true,"evidence":[
                {"sourceIndex":1,"sentenceIndex":1,"relation":"AGREES"},
                {"sourceIndex":0,"sentenceIndex":0,"relation":"DISAGREES"},
                {"sourceIndex":2,"sentenceIndex":1,"relation":"QUALIFIES","text":"Invented quote"},
                {"sourceIndex":2,"sentenceIndex":null,"relation":"NOT_FOUND"}
            ]}]
        }"""
        val result = Discovery.groundedStory(seed, listOf(local, seed, regional), response)
        val story = decodeStory(encodeStory(result))
        assertEquals(listOf(Detail(1, 1, listOf(Evidence(0, 1, Relation.QUALIFIES)), true)), story.additions)
        val row = story.coverageRows().single()
        assertTrue(row.hasGap)
        assertEquals(local.sentences[1], row.label)
        assertEquals(listOf(
            CoverageCell(seed, CoverageStatus.NOT_FOUND, null),
            CoverageCell(regional, CoverageStatus.QUALIFIES, regional.sentences[1]),
            CoverageCell(local, CoverageStatus.ORIGINAL, local.sentences[1])
        ), row.cells)
    }

    @Test fun invalidOptionalReferencesDoNotDisplaceValidClaimsOrDetails() {
        val limited = regional.copy(sentences = regional.sentences + listOf("x".repeat(10_000), "Outside review."))
        val entries = listOf(
            "null", "[]", """{"sourceIndex":1,"sentenceIndex":0,"relation":"UNKNOWN"}""",
            """{"sourceIndex":1,"sentenceIndex":null,"relation":"QUALIFIES"}""",
            """{"sourceIndex":1,"relation":"NOT_FOUND"}""",
            """{"sourceIndex":1,"sentenceIndex":0,"relation":"NOT_FOUND"}""",
            """{"sourceIndex":1.5,"sentenceIndex":1,"relation":"AGREES"}""",
            """{"sourceIndex":"1","sentenceIndex":1,"relation":"AGREES"}""",
            """{"sourceIndex":-1,"sentenceIndex":null,"relation":"NOT_FOUND"}""",
            """{"sourceIndex":9,"sentenceIndex":null,"relation":"NOT_FOUND"}"""
        ) + listOf("-1", "0.4", "3", "1234", "\"0\"").map {
            """{"sourceIndex":1,"sentenceIndex":$it,"relation":"UNCLEAR"}"""
        }
        val response = """{
            "matches":[
                {"sourceIndex":0,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0},
                {"sourceIndex":1,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}
            ],
            "claims":[{"seedSentence":0,"evidence":[{"sourceIndex":1,"sentenceIndex":0,"relation":"AGREES"}]}],
            "additions":[{"sourceIndex":0,"sentenceIndex":1,"seedNotFound":"true","evidence":[${entries.joinToString()}]}]
        }"""
        val story = Discovery.groundedStory(seed, listOf(local, limited), response)
        assertEquals(1, story.claims.size)
        val row = story.coverageRows().single { it.additional }
        assertFalse(row.hasGap)
        assertEquals(local.sentences[1], row.label)
        assertEquals(listOf(CoverageStatus.UNASSESSED, CoverageStatus.ORIGINAL, CoverageStatus.UNASSESSED),
            row.cells.map { it.status })
    }

    @Test fun brokenSnapshotCannotSupplyPassagesBeyondEitherReviewLimit() {
        val long = regional.copy(sentences = List(81) { "Sentence $it." })
        val oversized = local.copy(sentences = listOf(local.sentences[0], "x".repeat(10_000), "Outside review."))
        val story = Story(seed, listOf(long, oversized), claims = listOf(
            Claim(0, listOf(Evidence(0, 80, Relation.AGREES), Evidence(1, 2, Relation.UNCLEAR))),
            Claim(1, listOf(Evidence(0, 0, Relation.NOT_FOUND), Evidence(1, null, Relation.DISAGREES))),
            Claim(3, emptyList())
        ), additions = listOf(Detail(0, 80), Detail(-1, 0), Detail(2, 0), Detail(1, 1)))
        val rows = story.coverageRows()
        assertEquals(2, rows.size)
        for (row in rows) {
            assertFalse(row.hasGap)
            assertTrue(row.cells.drop(1).all { it.passage == null && it.status == CoverageStatus.UNASSESSED })
        }
    }

    @Test fun restrictedOrMissingOriginalNeverProvidesAGapEvenWithStaleDetails() {
        val story = sample
        assertTrue(story.copy(seed = story.seed.copy(restricted = true)).coverageRows().isEmpty())
        assertTrue(story.copy(seed = story.seed.copy(sentences = emptyList())).coverageRows().isEmpty())
        assertTrue(Story(seed).coverageRows().isEmpty())
    }
}
