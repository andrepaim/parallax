package dev.parallax.app.discovery.topic

import dev.parallax.app.Action
import dev.parallax.app.Article
import dev.parallax.app.State
import dev.parallax.app.account.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TopicSearchTest {
    private val day = LocalDate.parse("2025-01-05")
    private val query = TopicQuery("Bridge project", "en", "US", day, day)
    private fun url(i: Int) = "https://site$i.org/report"
    private fun article(i: Int) = Article(url(i), "Bridge decision $i", "site$i.org", day.toString(),
        listOf("The city council voted $i.", "Officials explained plan $i.", "Residents heard results $i."))
    private fun answer(urls: List<String>): WebAnswer {
        var text = ""
        val links = urls.map { url -> WebLink(text.length, url).also { text += it.label } }
        return WebAnswer(text, links)
    }

    @Test fun boundedQuery() {
        assertThrows(IllegalArgumentException::class.java) { query.copy(phrase = " ") }
        assertThrows(IllegalArgumentException::class.java) { query.copy(start = day.plusDays(1)) }
        assertThrows(IllegalArgumentException::class.java) { query.copy(region = "ZZ") }
        assertThrows(IllegalArgumentException::class.java) { query.copy(searches = 3) }
        assertThrows(IllegalArgumentException::class.java) { query.prompt(1) }
        assertTrue(query.prompt(0).contains("Bridge project"))
    }

    @Test fun checksUniqueLinksOnceAndKeepsBothRanks() = runBlocking {
        val reads = mutableListOf<String>()
        val engine = TopicSearch({ answer(listOf(url(1), url(1)+"?utm_source=x", url(2))) }, {
            synchronized(reads) { reads.add(it) }
            article(if (it == url(1)) 1 else 2)
        })
        val result = engine.run(TopicRun(query.copy(searches = 2), 4)) {}
        assertEquals(Stage.COMPLETE, result.stage)
        assertEquals(2, reads.size)
        assertEquals(2, result.hits.size)
        assertEquals(4, result.hits.single { it.url == url(1) }.positions.size)
    }

    @Test fun childTimeoutAndMalformedRedirectDoNotLoseOtherResults() = runBlocking {
        val engine = TopicSearch({ answer(listOf(url(0), url(1), url(2))) }, { u ->
            when (u) {
                url(0) -> withTimeout(1) { awaitCancellation() }
                url(1) -> article(1).copy(url = "https://127.0.0.1/x")
                else -> article(2)
            }
        })
        val result = withTimeout(5000) { engine.run(TopicRun(query, 1)) {} }
        assertEquals(2, result.hits.count { it.access == Access.UNAVAILABLE })
        assertEquals(Access.REPORT, result.hits.first().access)
    }

    @Test fun officialErrorsStayVisibleAndSlowReadsSaveTheNextCall() = runBlocking {
        var time = 0L
        val engine = TopicSearch({ answer(listOf("https://www.bcb.gov.br/error", "https://www.bcb.gov.br/timeout")) },
            { address ->
                time = 125_000
                if (address.endsWith("timeout")) withTimeout(1) { awaitCancellation() }
                else error("no text")
            }, elapsed = { time })
        val result = engine.run(TopicRun(query.copy(searches = 2), 1)) {}
        assertEquals(1, result.calls)
        assertEquals(2, result.hits.count { it.access == Access.OFFICIAL && it.article == null })
        assertEquals(Stage.PARTIAL, result.stage)
    }

    @Test fun partialAndInaccessibleAreDistinct() = runBlocking {
        var calls = 0
        val engine = TopicSearch({
            if (calls++ > 0) throw AiFailure(AiProblem.AllowanceUsedUp)
            answer(listOf(url(0), url(1), url(2), url(3), "https://www.bcb.gov.br/doc.pdf"))
        }, { u ->
            when (u) {
                url(0) -> article(0).copy(restricted = true)
                url(1) -> article(1).copy(publishedAt = "")
                url(2) -> article(2).copy(publishedAt = "2000-01-01")
                else -> error("no readable text")
            }
        })
        val result = engine.run(TopicRun(query.copy(searches = 2), 1)) {}
        assertEquals(Stage.PARTIAL, result.stage)
        assertEquals(setOf(Access.RESTRICTED, Access.UNDATED, Access.OUTSIDE, Access.OFFICIAL, Access.UNAVAILABLE),
            result.hits.map { it.access }.toSet())
        assertEquals(2, result.calls)
    }

    @Test fun copiesDoNotProveIndependenceAndCorrectionsSurvive() {
        val copies = (1..7).map {
            val text = article(1).sentences
            val article = article(it).copy(sentences = if (it == 7) text + "Correction." else text,
                title = if (it == 7) "Correction to the bridge report" else "Bridge")
            TopicHit(url(it), listOf(0 to it), 0, article.publisher, Access.REPORT, article)
        }
        val ordered = order(query, copies)
        assertEquals(2, ordered.count { it.access == Access.REPORT })
        assertEquals(5, ordered.count { it.access == Access.COPY })
        val correction = copies.last().copy(positions = listOf(0 to 0))
        assertEquals(2, order(query, listOf(correction, copies.first())).count { it.access == Access.REPORT })
    }

    @Test fun accountAndCancellationInvalidateCallbacks() = runTest {
        var generation = 3L
        val state = MutableStateFlow(State(connected = true))
        val response = CompletableDeferred<WebAnswer>()
        val session = TopicSession(this, state, { generation }, { _, _ -> response.await() }, { article(1) })
        session.open()
        session.start(Action.SearchTopic(query, 2))
        assertNull(state.value.explore?.run)
        session.start(Action.SearchTopic(query, 3))
        yield()
        session.cancel()
        response.complete(answer(listOf(url(1))))
        yield()
        assertEquals(Stage.CANCELLED, state.value.explore?.run?.stage)
        session.close()
        generation++
        session.open()
        session.start(Action.SearchTopic(query, 3))
        assertNull(state.value.explore?.run)
        assertTrue(state.value.history.isEmpty())
    }
}
