package dev.parallax.app

import org.junit.Assert.*
import org.junit.Test

class EventPageTest {
    private val original = Article("https://one.org", "Vote", "one.org", "2025-02-02", listOf("It passed.", "The total was three."))
    private val source = original.copy(url = "https://two.org", publisher = "two.org", sentences = listOf("Yes.", "It was four."))
    private val story = Story(original, listOf(source), listOf(
        Claim(0, listOf(Evidence(0, 0, Relation.AGREES))),
        Claim(1, listOf(Evidence(0, 1, Relation.DISAGREES))),
    ), savedAt = 10)

    @Test fun conflictComesFirstAndResolvesOnlyItsOwnEdition() {
        val before = story.eventPage()
        val after = story.copy(sources = listOf(source.copy(sentences = listOf("Yes.", "Now five."))), savedAt = 20).eventPage()
        assertEquals("It was four.", before.claims.first().citations.single().passage)
        assertEquals("Now five.", after.claims.first().citations.single().passage)
        assertEquals(10L, before.revision)
        assertTrue(before.claims.first().disputed)
        assertFalse(before.claims.last().disputed)
    }

    @Test fun unavailableIndicesAndRestrictedReportsCannotBecomeEvidence() {
        val page = story.copy(claims = listOf(Claim(88, emptyList()), Claim(0,
            listOf(Evidence(0, 16, Relation.AGREES))))).eventPage()
        assertEquals(1, page.incomplete)
        assertEquals(1, page.claims.single().missing)
        assertTrue(page.claims.single().citations.isEmpty())
        assertTrue(story.copy(seed = original.copy(restricted = true)).eventPage().claims.isEmpty())
    }

    @Test fun relatedReportsRemainSeparateFromEvidenceAfterSaving() {
        val excluded = (1..6).map { source.copy(url = "https://copy$it.org").related(RelatedReason.OVERLAP, original.url) }
        val page = decodeStory(encodeStory(story.copy(relatedReports = excluded))).eventPage()
        assertEquals(6, page.overlapGroups[original.url]?.size)
        assertEquals(1, page.claims.first().citations.size)
        assertTrue(decodeStory(encodeStory(story)).eventPage().overlapGroups.isEmpty())
    }

    @Test fun documentOutsideItsOwnSnapshotIsIgnored() {
        val old = PrimaryRecord(source, RecordKind.GOVERNMENT, listOf(DocumentMatch(0, 17, Relation.AGREES)))
        val page = story.copy(documents = DocumentResearch(listOf(old), emptyList())).eventPage()
        assertEquals(listOf("Yes."), page.claims.last().citations.map { it.passage })
    }

    @Test fun detailsCanComeFromAnotherReportAndDocumentsKeepTheirRoles() {
        val doc = PrimaryRecord(source.copy(url = "file:local"), RecordKind.IMPORTED_PDF,
            listOf(DocumentMatch(0, 0, Relation.QUALIFIES)))
        val page = story.copy(documents = DocumentResearch(listOf(doc), emptyList()), additions = listOf(Detail(0, 0))).eventPage()
        assertEquals("Yes.", page.claims.last().lead.passage)
        assertTrue(page.claims[1].citations.any { it.role.contains("Local PDF") })
    }
}
