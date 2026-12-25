package dev.parallax.app.discovery.topic

import dev.parallax.app.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow

class EventGroupsTest {
    private val day = LocalDate.parse("2026-01-03")
    private val query = TopicQuery("Bridge vote", "en", "US", day, day)
    private val run = TopicRun(query, 1, Stage.COMPLETE, (0..3).map {
        val url = "https://site$it.org?private=omit"
        val article = Article(url, "Bridge", "site$it.org", day.toString(),
            listOf("The city council voted to fund repairs.", "The mayor signed a contract.", "z".repeat(2500)))
        TopicHit(url, listOf(0 to it), System.currentTimeMillis(), article.publisher,
            if (it == 3) Access.COPY else Access.REPORT, article)
    })
    private val reply = """{"events":[{"members":[{"report":0,"sentence":0},{"report":1,"sentence":0}]},
        {"members":[{"report":0,"sentence":1},{"report":2,"sentence":1}]}]}"""

    @Test fun jointReportCanCoverTwoEventsWithoutConnectingThem() {
        val inputs = EventInputs(run)
        val groups = inputs.parse(reply)
        assertEquals(2, groups.size)
        assertEquals(0, groups.first().matches.first().sentence)
        assertEquals(1, groups.last().matches.first().sentence)
        assertFalse(inputs.payload().contains("private"))
        assertFalse(inputs.payload().contains("site3.org"))
        assertFalse(inputs.payload().contains("zzzzzzzzzz"))
    }

    @Test fun rejectOmittedArticlesRepeatedMembersAndUnsentReferences() {
        val inputs = EventInputs(run)
        for (value in listOf("3", "0", "1.0", "\"1\"")) {
            assertThrows(IllegalArgumentException::class.java) { inputs.parse(reply.replace("\"report\":1", "\"report\":$value")) }
        }
        assertThrows(IllegalArgumentException::class.java) { inputs.parse(reply.replace("\"sentence\":1", "\"sentence\":2")) }
        assertThrows(IllegalArgumentException::class.java) { inputs.parse(reply.replace("\"sentence\":1", "\"sentence\":0")) }
    }

    @Test fun separateAndUndoKeepEverySource() = runTest {
        val current = Explore(0, run, groups = EventInputs(run).parse(reply))
        val state = MutableStateFlow(State(connected = true, explore = current))
        val session = TopicSession(this, state, { 0 }, { _, _ -> error("No network") }, { error("No reads") })
        session.separate(current.groups!!.first().matches.first())
        assertEquals(1, state.value.explore?.groups?.size)
        assertEquals(4, state.value.explore?.run?.hits?.size)
        session.undoSeparation()
        assertEquals(current, state.value.explore)
    }
}
