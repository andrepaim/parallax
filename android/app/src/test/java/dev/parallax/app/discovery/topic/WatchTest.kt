package dev.parallax.app.discovery.topic

import dev.parallax.app.Article
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class WatchTest {
    private val page = Article("https://news.org/story", "Roads", "News", "2026-01-01", listOf("Bridge open."))
    private val first = TopicItem(page.url, page.title, page.publisher, page.publishedAt,
        digest("Roads\nBridge open."), "New report", 1, 1, true, marker = "")
    private val off = FollowedTopic("id", "roads", "en", "US", 1, 1, listOf(first),
        listOf(TopicCheck(1, 1, 1, 0, false, page.publishedAt, page.publishedAt)))
    private val on = off.copy(watch = Watch(first.url, false, "ticket"))
    private val now = Instant.parse("2026-02-02T08:00:00Z").toEpochMilli()

    @Test fun onlyApprovedDirectPagesDuringDaylightWithinBudget() {
        assertFalse(off.due(now, ZoneOffset.UTC))
        assertTrue(on.due(now, ZoneOffset.UTC))
        assertTrue(on.copy(lastAttempt = now - CHECK_INTERVAL).due(now, ZoneOffset.UTC))
        assertFalse(on.copy(lastAttempt = now - CHECK_INTERVAL + 1).due(now, ZoneOffset.UTC))
        assertFalse(on.copy(lastAttempt = now + CHECK_INTERVAL).due(now, ZoneOffset.UTC))
        assertFalse(on.due(now - 1, ZoneOffset.UTC))
        assertFalse(on.due(now + CHECK_INTERVAL / 2, ZoneOffset.UTC))
        assertFalse(on.copy(paused = true).due(now, ZoneOffset.UTC))
        for (suffix in listOf("?private=1", ".pdf", "#frag")) assertFalse(watchable(first.copy(url = first.url + suffix)))
    }

    @Test fun revokedAndSupersededChecksCannotWrite() {
        for (changed in listOf(off, on.copy(paused = true), on.copy(lastAttempt = now + 5),
            on.copy(items = listOf(first.copy(fingerprint = digest("Other")))),
            on.copy(watch = Watch(page.url, false, "changed")))) {
            assertEquals(changed, changed.finishWatch(on, page, now))
        }
    }

    @Test fun changedMarkersAreCluesOnlyAndDoNotPersistText() {
        for (failed in listOf(null, page.copy(restricted = true), page.copy(url = "https://other.org/"))) {
            val result = on.finishWatch(on, failed, now)
            assertEquals(first, result.items.single())
            assertTrue(result.watch!!.status.startsWith("Unavailable"))
        }
        assertEquals(first, on.finishWatch(on, page, now).items.single())
        val ordinary = page.copy(sentences = listOf("The correction came yesterday."))
        assertEquals("Text changed", on.finishWatch(on, ordinary, now).items.single().change)
        val correction = page.copy(sentences = listOf("Correção: A ponte fechou."))
        val revised = on.finishWatch(on, correction, now)
        assertFalse(revised.toString().contains("A ponte fechou"))
        assertEquals("Possible correction", today(listOf(revised)).single().report.change)
        assertFalse(revised.items.single().read)
        val edit = correction.copy(title = "New title")
        assertEquals("Possible correction", revised.finishWatch(revised, edit, now + CHECK_INTERVAL).items.single().change)
        val seen = revised.copy(items = listOf(revised.items.single().copy(read = true)))
        assertEquals("Text changed", seen.finishWatch(seen, edit, now + CHECK_INTERVAL).items.single().change)
        val missing = seen.finishWatch(seen, ordinary, now + CHECK_INTERVAL)
        val restored = missing.finishWatch(missing, correction, now + 2 * CHECK_INTERVAL)
        assertEquals("Text changed", restored.items.single().change)
        val pending = revised.finishWatch(revised, ordinary, now + CHECK_INTERVAL)
        assertEquals("Possible correction", pending.items.single().change)
        val legacy = on.copy(items = listOf(first.copy(marker = null)))
        assertEquals("Text changed", legacy.finishWatch(legacy, correction, now).items.single().change)
        val baseline = legacy.finishWatch(legacy, page, now)
        assertEquals("", baseline.items.single().marker)
        assertEquals("Possible correction", baseline.finishWatch(baseline, correction, now + CHECK_INTERVAL).items.single().change)
    }

    @Test fun aPausedTopicRejectsManualUpdates() {
        val check = on.checks.single()
        val run = TopicRun(on.query(java.time.LocalDate.parse(check.end)), 1, Stage.COMPLETE,
            listOf(TopicHit(first.url, listOf(0 to 1), now, first.publisher, Access.REPORT, page)))
        assertThrows(IllegalArgumentException::class.java) { observe(run, on.copy(paused = true), now) }
    }
}
