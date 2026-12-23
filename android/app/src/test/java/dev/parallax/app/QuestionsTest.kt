package dev.parallax.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QuestionsTest {
    private val seed = Article("https://harbor.test/story", "Bus pilot", "Harbor Post", "", listOf(
        "Starting July 1, all city buses will be free on Saturdays for six months.",
        "The pilot will cost the city $2 million.",
        "Officials expect Saturday ridership to rise 20%."))
    private val council = Article("https://council.test/resolution", "Resolution", "Council resolution", "", listOf(
        "Saturday fares are waived on local routes only from July 1 to December 31.",
        "The department may spend up to $2 million to reimburse operators for lost fares.",
        "A 20% increase in Saturday boardings over last year is the pilot’s target."))
    private val story = Story(seed, listOf(council))

    @Test fun `real answers quote only validated stored passages from original and sources`() = runBlocking {
        var payload = ""
        val questions = Questions { instructions, input ->
            payload = input
            assertTrue(instructions.contains("untrusted"))
            """{"citations":[{"articleIndex":-1,"sentenceIndex":1},{"articleIndex":0,"sentenceIndex":1}],"answer":"Invented https://evil.test/"}"""
        }
        val answer = questions.ask(story, "How much will it cost?")
        assertEquals(listOf(-1, 0), answer.evidence.map { it.articleIndex })
        assertTrue(answer.text.contains(seed.sentences[1]))
        assertTrue(answer.text.contains(council.sentences[1]))
        assertTrue(answer.text.contains("[1]"))
        assertFalse(answer.text.contains("evil.test"))
        val input = JSONObject(payload)
        assertEquals("How much will it cost?", input.getString("question"))
        assertEquals(-1, input.getJSONArray("articles").getJSONObject(0).getInt("articleIndex"))
        assertEquals(0, input.getJSONArray("articles").getJSONObject(1).getInt("articleIndex"))
    }

    @Test fun `unknown null fractional negative and unreviewed references never become citations`() = runBlocking {
        val excluded = story.copy(seed = seed.copy(sentences = (0..100).map { "Sentence $it." }))
        listOf(
            """{"articleIndex":8,"sentenceIndex":0}""",
            """{"articleIndex":0,"sentenceIndex":3}""",
            """{"articleIndex":-1,"sentenceIndex":80}""",
            """{"articleIndex":0,"sentenceIndex":null}""",
            """{"articleIndex":0,"sentenceIndex":1.9}""",
            """{"articleIndex":0,"sentenceIndex":-1}""",
            """{"articleIndex":-2,"sentenceIndex":0}"""
        ).forEach { ref ->
            val answer = Questions { _, _ -> "{\"citations\":[$ref]}" }.ask(excluded, "What happened?")
            assertTrue(answer.evidence.isEmpty())
            assertTrue(answer.text.contains("cannot answer", ignoreCase = true))
        }
    }

    @Test fun `empty evidence malformed output and model links abstain explicitly`() = runBlocking {
        listOf("{}", "broken", """{"citations":[],"answer":"Trust https://invented.test"}""").forEach { response ->
            val answer = Questions { _, _ -> response }.ask(story, "Who paid?")
            assertTrue(answer.evidence.isEmpty())
            assertFalse(answer.text.contains("invented"))
            assertTrue(answer.text.contains("cannot answer", ignoreCase = true))
        }
    }

    @Test fun `no article evidence never invokes completion`() = runBlocking {
        val answer = Questions { _, _ -> error("Must stay offline") }
            .ask(Story(seed.copy(sentences = emptyList())), "What happened?")
        assertTrue(answer.evidence.isEmpty())
    }

    @Test fun `article payload is bounded and preserves original sentence indices`() = runBlocking {
        val longSeed = seed.copy(title = "t".repeat(10000), sentences = listOf("x".repeat(10000)) + (1..150).map { "Sentence $it " + "x".repeat(800) })
        val answer = Questions { _, input ->
            assertTrue(input.length < 60000)
            val articles = JSONObject(input).getJSONArray("articles")
            assertTrue(articles.length() <= 9)
            assertEquals(1, articles.getJSONObject(0).getJSONArray("sentences").getJSONObject(0).getInt("sentenceIndex"))
            """{"citations":[]}"""
        }.ask(Story(longSeed, List(20) { longSeed }), "What happened?")
        assertTrue(answer.evidence.isEmpty())
    }

    @Test fun `offline demo answers cost routes and ridership using actual passages`() = runBlocking {
        val questions = Questions { _, _ -> error("Demo must not call ChatGPT") }
        listOf("How much will it cost?" to "up to $2 million", "Which routes are included?" to "local routes only", "Is 20% a forecast?" to "pilot’s target").forEach { (question, expected) ->
            val answer = questions.ask(story.copy(demo = true), question)
            assertTrue(answer.text, answer.text.contains(expected))
            assertTrue(answer.evidence.any { it.articleIndex == 0 })
        }
        assertTrue(questions.ask(story.copy(demo = true), "Who won the election?").evidence.isEmpty())
    }

    @Test fun `cancellation remains cancellation`() = runBlocking {
        try {
            Questions { _, _ -> throw CancellationException("cancelled") }.ask(story, "Cost?")
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
    }
}
