package dev.parallax.app.discovery.topic

import dev.parallax.app.*
import java.time.LocalDate
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.account.WebLink
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.MutableStateFlow

class EventGroupsTest {
    private val day = LocalDate.parse("2026-01-03")
    private val query = TopicQuery("Bridge vote", "en", "US", day, day)
    private val run = TopicRun(query, 1, Stage.COMPLETE, (0..3).map {
        val url = "https://site$it.org/?private=omit"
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
        session.separate(current.groups.first().matches.first())
        assertEquals(1, state.value.explore?.groups?.size)
        assertEquals(4, state.value.explore?.run?.hits?.size)
        session.undoSeparation()
        assertEquals(current, state.value.explore)
    }

    @Test fun interruptedGroupingCannotChangeAnotherSearchOrAccount() = runBlocking {
        for (mode in listOf("cancel", "switch", "changed", "replace", "success")) {
            var generation = 1L
            val state = MutableStateFlow(State(connected = true))
            val data = CompletableDeferred<String>()
            val started = CompletableDeferred<Unit>()
            val session = TopicSession(this, state, { generation }, { _, _ ->
                var text = ""
                val links = run.hits.map { hit -> WebLink(text.length, hit.url).also { text += it.label } }
                WebAnswer(text, links)
            }, { url -> run.hits.first { it.url == url }.article!!.copy(sentences = listOf(url, "Reported.")) },
                { _, _ -> started.complete(Unit); data.await() })
            session.open()
            val request = Action.SearchTopic(query, 1)
            session.start(request)
            withTimeout(5000) {
                while (state.value.explore?.run?.stage == Stage.SEARCHING) yield()
                session.group(state.value.explore!!.run!!.revision)
                started.await()
            }
            when (mode) {
                "cancel" -> session.cancelGroups()
                "switch", "changed" -> generation++
                "replace" -> session.start(request)
            }
            if (mode == "changed") data.completeExceptionally(CancellationException("Account changed")) else data.complete(reply)
            withTimeout(5000) {
                while (state.value.explore?.grouping == true || state.value.explore?.run?.stage == Stage.SEARCHING) yield()
            }
            if (mode == "success") {
                assertEquals(2, state.value.explore?.groups?.size)
                session.start(request)
            }
            assertNull(state.value.explore?.groups)
            if (mode in setOf("changed", "switch")) assertNull(state.value.explore)
            session.close()
        }
    }
}
