package dev.parallax.app

import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.Discovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class FollowingTest {
    private val html = """
        <h1>City votes on a budget for free buses</h1><article>
        <p>The city council approved a pilot program to provide free transport every Saturday.</p>
        <p>The new budget sets a ceiling on spending, according to the official council minutes.</p>
        <p>The trial is expected to bring a substantial increase in the number of people taking the bus to work.</p>
        </article>
    """
    private fun story(id: Int) = Story(ArticleText.extract("https://www.bbc.com/news/story$id", html), followed = true)
    private fun reader(fetch: suspend (String) -> Pair<String,String>) =
        Discovery({ error("Unexpected search") }, { _, _ -> error("Unexpected model request") }, fetch)

    @Test fun selectedOriginalsAreCheckedOnceAndHandleIndividualFailures() = runBlocking {
        val stories = listOf(story(1), story(2), story(3), story(4).copy(followed = false),
            story(5).let { it.copy(seed = it.seed.copy(pasted = true)) }, story(6))
        val requested = mutableListOf<String>()
        val results = mutableListOf<CheckOutcome>()
        val engine = reader { url ->
            requested.add(url)
            when {
                url.endsWith("1") -> url to html.replace("Saturday", "Friday")
                url.endsWith("2") -> throw IOException("Offline")
                else -> url to html
            }
        }
        val urls = stories.take(5).map { it.seed.url }
        checkFollowing(stories, urls + urls.first() + "https://unselected.example", engine,
            { index, total -> assertEquals(5, total); assertEquals(results.size + 1, index) }) { old, status, result ->
            results.add(status)
            when (status) {
                CheckOutcome.CHANGED -> {
                    assertTrue(result!!.archive)
                    assertTrue(result.story.unread)
                    assertTrue(result.story.seed.sentences.any { "Friday" in it })
                }
                CheckOutcome.UNCHANGED -> assertEquals(old, result!!.story.copy(checkedAt = null))
                else -> assertNull(result)
            }
        }
        assertEquals(urls.take(3), requested)
        assertEquals(listOf(CheckOutcome.CHANGED, CheckOutcome.UNAVAILABLE, CheckOutcome.UNCHANGED,
            CheckOutcome.SKIPPED, CheckOutcome.SKIPPED), results)
    }

    @Test fun cancellingStopsRemainingChecksAndPreservesCompletedOnes() {
        val stories = (1..3).map { story(it) }
        val requested = mutableListOf<String>()
        val finished = mutableListOf<Story>()
        val engine = reader { url ->
            requested.add(url)
            if (requested.size == 2) throw CancellationException()
            url to html
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { checkFollowing(stories, stories.map { it.seed.url }, engine, { _, _ -> }) { old, _, _ -> finished.add(old) } }
        }
        assertEquals(2, requested.size)
        assertEquals(stories.take(1), finished)
    }
}
