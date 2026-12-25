package dev.parallax.app.discovery.topic

import dev.parallax.app.Article
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TopicJournalTest {
    private val end = LocalDate.parse("2026-01-12")
    private val query = TopicQuery("Transit", "pt", "BR", end.minusDays(6), end)
    private fun run(text: String, path: String = "1"): TopicRun {
        val article = Article("https://site.com/$path", "New route", "site.com", end.toString(), listOf(text))
        return TopicRun(query, 1, Stage.COMPLETE, listOf(TopicHit(article.url, listOf(0 to 1),
            1900000000000, article.publisher, Access.REPORT, article)))
    }

    @Test fun manualCheckRollsTheSameWindowAndKeepsUnknowns() {
        val initial = observe(run("First version"), null, 1)
        val later = initial.query(end.plusDays(1))
        assertEquals(end.minusDays(5), later.start)
        assertTrue(initial.matches(later))
        assertFalse(initial.matches(later.copy(region = "US")))
        val checked = observe(run("First version").copy(query = later), initial, 2)
        assertEquals(0, checked.checks.first().changedCount)
        assertEquals(1L, checked.items.first().changed)
        assertFalse(checked.toString().contains("First version"))
        val next = observe(run("Another", "2").copy(stage = Stage.PARTIAL, query = later), checked, 3)
        assertTrue(next.checks.first().partial)
        assertEquals(2, next.items.size)
        val changed = observe(run("Revised version").copy(query = later), next, 4)
        assertEquals(1, changed.checks.first().changedCount)
        assertEquals(1L, changed.items.first().firstSeen)
        assertEquals(4L, changed.items.first().changed)
    }

    @Test fun persistentLinksRemainAfterManyNewOnes() {
        val first = run("First")
        var topic = observe(first, null, 1)
        for (i in 2..60) topic = observe(first.copy(hits = first.hits + run("More", i.toString()).hits), topic, i.toLong())
        assertEquals(1L, topic.items.first().firstSeen)
        assertEquals(1, topic.checks.first().newCount)
        assertThrows(IllegalArgumentException::class.java) {
            observe(first.copy(query = topic.query(end.minusDays(1))), topic, 99)
        }
    }

    @Test fun blankMetadataCannotPoisonTheJournal() {
        val original = run("Story")
        val hit = original.hits.single()
        val bad = hit.copy(article = hit.article!!.copy(title = "  "))
        val mixed = original.copy(hits = listOf(bad, hit))
        assertEquals("New route", observe(mixed, null, 1).items.single().title)
        assertThrows(IllegalArgumentException::class.java) {
            observe(original.copy(hits = listOf(bad)), null, 1)
        }
    }

    @Test fun editedTextBecomesUnreadAndMuteSurvives() {
        val initial = observe(run("One"), null, 1)
        val marked = listOf(initial).markRead(initial.items.first(), true).single().copy(muted = true)
        val same = observe(run("One"), marked, 2)
        assertTrue(same.items.first().read)
        val fresh = observe(run("Edited"), same, 3)
        assertTrue(fresh.muted)
        assertFalse(fresh.items.first().read)
    }

    @Test fun limitsAndPause() {
        var topic = observe(run("One"), null, 1)
        for (i in 2..60) topic = observe(run("More", i.toString()), topic, i.toLong())
        assertEquals(40, topic.items.size)
        assertEquals(12, topic.checks.size)
        assertThrows(IllegalArgumentException::class.java) { observe(run("New"), topic.copy(paused = true), 100) }
        assertThrows(IllegalArgumentException::class.java) { observe(run("One").copy(stage = Stage.CANCELLED), null, 1) }
    }
}
