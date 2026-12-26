package dev.parallax.app.discovery.topic

import org.junit.Assert.*
import org.junit.Test

class TodayTest {
    private val link = TopicItem("https://example.org/a", "News", "example.org", "2025-01-01",
        "first", "New report", 1, 3)
    private val edit = link.copy(url = "https://example.org/b", change = "Text changed", changed = 2)
    private val check = TopicCheck(3, 2, 1, 1, false, "2025-01-01", "2025-01-01")
    private val topic = FollowedTopic("a", "Transport", "en", "US", 1, 1, listOf(link, edit), listOf(check))

    @Test fun localFeedHidesPausedAndMutedAndExplainsSharedLinks() {
        val other = topic.copy(id = "b", checks = listOf(check.copy(partial = true)))
        val items = today(listOf(topic, other, topic.copy(paused = true), topic.copy(muted = true)))
        assertEquals(2, items.size)
        assertEquals(2, items.first().topics.size)
        assertTrue(items.first().partial)
        assertEquals(edit, items.first().report)
        assertEquals(link, today(listOf(topic), chronological = true).first().report)
    }

    @Test fun laterTopicInheritsReadStateForMatchingTextOnly() {
        val first = listOf(topic).markRead(edit, true)
        val next = topic.copy(id = "next", items = listOf(edit.copy(change = "New report", changed = 15))).withReadState(first)
        assertTrue(next.items.single().read)
        val card = today(first + next).single { it.report.url == edit.url }
        assertFalse(card.unread)
        assertEquals("Text changed", card.report.change)
        assertEquals(edit.changed, card.report.changed)
        assertTrue(today(listOf(next)).none { it.unread })
    }

    @Test fun flagsRoundTripWithDefaultsForEarlierJournals() {
        val codec = com.google.gson.Gson()
        val flags = topic.copy(muted = true, items = listOf(link.copy(read = true)))
        val encoded = codec.toJson(flags)
        assertEquals(flags, codec.fromJson(encoded, FollowedTopic::class.java))
        val earlier = encoded.replace(",\"read\":true", "").replace(",\"muted\":true", "")
        val old = codec.fromJson(earlier, FollowedTopic::class.java)
        assertFalse(old.muted)
        assertFalse(old.items.single().read)
    }

    @Test fun newTopicMayFindAnEditToAnExistingStory() {
        val update = link.copy(fingerprint = "different", changed = 9)
        val entry = today(listOf(topic, topic.copy(id = "b", items = listOf(update)))).first()
        assertEquals("Text changed", entry.report.change)
        assertEquals(9L, entry.report.changed)
    }

    @Test fun markReadOnlyAffectsTheInspectedText() {
        val latest = edit.copy(changed = 5, fingerprint = "second")
        val rows = listOf(topic, topic.copy(id = "b", items = listOf(latest)))
        val old = rows.markRead(edit, true)
        assertTrue(today(old).first().unread)
        val updated = old.markRead(latest, true)
        assertFalse(today(updated).last().unread)
        assertTrue(today(updated.markRead(latest, false)).first().unread)
    }
}
