package dev.parallax.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PerspectiveHistoryTest {
    private val sample = edition(File("src/main/assets/edition.json").readText()).copy(demo = false)

    @Test fun olderComparisonCanGainPerspectivesAndReopenOffline() {
        val legacy = encodeStory(sample.copy(perspectives = null))
        assertFalse(legacy.contains("\"perspectives\""))
        val old = decodeStory(legacy)
        assertNull(old.perspectives)
        assertEquals(sample.claims, old.claims)
        val saved = decodeStory(encodeStory(old.copy(perspectives = sample.perspectives)))
        assertNotNull(saved.perspectives)
        assertEquals(sample, storyForRead(sample.seed, listOf(saved)))
        saved.perspectives!!.language.forEach { assertTrue(saved.passage(it.ref)!!.contains(it.phrase)) }
    }

    @Test fun reorderedOrEditedReportsInvalidateTheAnalysis() {
        val refresh = sample.copy(perspectives = null)
        val revised = refresh.sources.map { it.copy(sentences = it.sentences.reversed()) }
        listOf(refresh.copy(sources = revised), refresh.copy(sources = refresh.sources.reversed()),
            refresh.copy(seed = refresh.seed.copy(title = "Changed"))).forEach {
            assertNull(comparisonForSave(sample, it).perspectives)
        }
    }

    @Test fun unchangedReportsAndFailedComparisonsRetainEvidence() {
        val refresh = sample.copy(perspectives = null, summary = "Rechecked")
        assertEquals(sample.perspectives, comparisonForSave(sample, refresh).perspectives)
        assertEquals(refresh.summary, comparisonForSave(sample, refresh).summary)
        val failed = comparisonForSave(sample, Story(sample.seed))
        assertEquals(sample.perspectives, failed.perspectives)
        assertEquals(sample.sources, failed.sources)
        val onlyPerspectives = sample.copy(claims = emptyList(), additions = null)
        assertTrue(onlyPerspectives.hasComparison)
        assertEquals(sample.perspectives, comparisonForSave(onlyPerspectives, Story(sample.seed)).perspectives)
    }

    @Test fun restrictedReportsKeepTheirPositionsButNeverSupplyEvidence() {
        val restricted = sample.copy(seed = sample.seed.copy(restricted = true),
            sources = sample.sources.mapIndexed { i, source -> source.copy(restricted = i == 1) })
        assertEquals(listOf(0, 2), restricted.perspectiveArticles().map { it.index })
        for (i in listOf(-2, -1, 1, 3)) {
            assertNull(restricted.passage(PassageRef(i, -1)))
            assertNull(restricted.passage(PassageRef(i, 0)))
        }
        assertEquals(sample.sources[2].title, restricted.passage(PassageRef(2, -1)))
        assertNull(restricted.passage(PassageRef(2, -2)))
        assertNull(restricted.passage(PassageRef(2, 80)))
        assertNull(sample.passage(PassageRef(1, 2)))
    }
}
