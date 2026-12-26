package dev.parallax.app.discovery.topic

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class TrendsTest {
    private val now = Instant.parse("2026-12-26T00:00:00Z")
    private val row = """<item><title>São Paulo</title><pubDate>Fri, 25 Dec 2026 15:40:00 -0800</pubDate>
        <link>https://other.org/</link><news><title>Other news</title></news></item>"""
    private val feed = """<rss><channel><link>https://trends.google.com/trending/rss?geo=BR</link>$row$row</channel></rss>"""

    @Test fun onlyDirectRecentTitlesInRequestedRegion() {
        assertEquals("São Paulo", parseTrends(feed, "BR", now).single().title)
        assertTrue(parseTrends(feed, "BR", now.plusSeconds(3 * 86400)).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { parseTrends(feed, "US", now) }
        assertThrows(IllegalArgumentException::class.java) { trendsUrl("XX&query=test") }
        assertThrows(IllegalArgumentException::class.java) { parseTrends("<!DOCTYPE rss>$feed", "BR", now) }
    }

    @Test fun onlyEqualAdjacentCompleteWindowsShowIncreases() {
        val latest = TopicCheck(1800000000000L, 5, 5, 0, false, "2026-01-08", "2026-01-14", now.toEpochMilli())
        val previous = TopicCheck(1790000000000L, 3, 3, 0, false, "2026-01-01", "2026-01-07", now.toEpochMilli())
        val topic = FollowedTopic("t", "New routes", "en", "US", 7, 1, emptyList(), listOf(latest, previous))
        assertEquals(topic, activityChanges(listOf(topic)).single().topic)
        assertNull(topic.nextCompletedEnd(java.time.LocalDate.parse("2026-01-21")))
        assertEquals("2026-01-22", topic.query(topic.nextCompletedEnd(java.time.LocalDate.parse("2026-01-22"))!!).end.plusDays(1).toString())
        val lateSave = previous.copy(searchedAt = Instant.parse("2026-01-07T23:00:00Z").toEpochMilli())
        for (bad in listOf(lateSave, previous.copy(searchedAt = 0), previous.copy(partial = true), previous.copy(end = latest.start), previous.copy(count = 1),
            previous.copy(count = 7), previous.copy(start = "2026-01-03"))) {
            assertTrue(activityChanges(listOf(topic.copy(checks = listOf(latest, bad)))).isEmpty())
        }
    }
}
