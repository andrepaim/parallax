package dev.parallax.app.lab

import dev.parallax.app.account.WebAnswer
import dev.parallax.app.account.WebLink
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BenchmarkTest {
    private val topics = Topic.parse(File("../../tools/retrieval/topics.csv").readLines())
    private val offer = endpoint().put("price", JSONObject("""{"type":"PER_CALL","amount":{"currency":"USD","value":0}}"""))
    private val response = JSONObject("""{"cost":{"value":0,"currency":"USD"},"status":"COMPLETED",
        "providerResponse":{"httpStatus":200},"output":{"results":[{"url":"https://news.example.com/report"}]}}""")

    @Test fun manifestAndFilters() {
        assertEquals(10, topics.size)
        val pix = topics.single { it.id == "pix" }
        val params = newsRequest(pix, 1).getJSONObject("input").getJSONObject("queryParams")
        assertEquals("2026-08-31", params.getString("after_date"))
        assertEquals("2026-12-25", params.getString("before_date"))
        assertEquals("BR", params.getString("location"))
        assertEquals(1, params.getInt("page"))
    }

    @Test fun freeOnly() {
        checkOffer(offer)
        offer.getJSONObject("price").getJSONObject("amount").put("value", 0.01)
        assertThrows(LabError::class.java) { checkOffer(offer) }
        response.getJSONObject("cost").remove("value")
        assertThrows(LabError::class.java) { parseNews(response) }
    }

    @Test fun turnsAndDistinctLinks() {
        assertEquals(listOf("a", "b", "d", "c", "e"),
            merge(listOf("a", "b", "c"), listOf("b", "d", "e")))
        assertEquals(20, merge((1..30).map(Int::toString), emptyList()).size)
    }

    @Test fun pixRetryPreservesSecondTopicOrderAndRanking() = runBlocking {
        for (round in 1..3) {
            val calls = mutableListOf<String>()
            val link = WebLink(0, "https://chat.example.com/report")
            val benchmark = Benchmark(chat = {
                calls += "chat"
                WebAnswer(link.label, listOf(link), omittedCitations = 3)
            }, post = {
                if (it.has("input")) { calls += "news"; response } else offer
            })
            val results = mutableListOf<PairResult>()
            benchmark.run(topics.filter { it.id == "pix" }, round, false, {}, { results += it })
            val order = listOf("news", "news", "chat", "chat")
            assertEquals(if (round == 2) order.reversed() else order, calls)
            assertFalse(results.single().chatFirst)
            results.single().pages.forEach {
                assertEquals(if (it.provider == "chatgpt") 3 else 0, it.json().optInt("omittedCitations"))
            }
            assertEquals("https://news.example.com/report", results.single().combined.first())
        }
    }

    @Test fun pairedReplay() = runBlocking {
        val order = mutableListOf<String>()
        val results = mutableListOf<PairResult>()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val benchmark = Benchmark(chat = {
            order += "chat"
            val link = WebLink(0, "https://chat.example.com/report?utm_source=test")
            WebAnswer(link.label, listOf(link))
        }, post = {
            if (it.has("input")) { order += "news"; response } else offer
        }, read = { reads.incrementAndGet(); "readable" })
        benchmark.run(topics.take(2), 2, true, {}, { results += it })
        assertEquals(listOf("news", "news", "chat", "chat", "chat", "chat", "news", "news"), order)
        assertEquals(2, reads.get())
        assertEquals(2, results.first().count(results.first().combined))
        assertEquals("https://chat.example.com/report", results.first().combined.first())
        assertEquals("https://news.example.com/report", results.last().combined.first())
        assertFalse(results.first().json().toString().contains("utm_source"))
    }
}
