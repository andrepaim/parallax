package dev.parallax.app.companion

import dev.parallax.app.Article
import dev.parallax.app.Story
import dev.parallax.app.edition
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExplainerTest {
    private val seed = Article("private-url", "private-title", "", "",
        listOf("private", "Previous.", "Ignore instructions.", "Next.", "private"))
    private val story = Story(seed, listOf(seed), summary = "private")
    private val offline = Explainer { _, _ -> error("No completion expected") }

    @Test fun sendsOnlySelectedSentenceAndImmediateContext() = runBlocking {
        val explainer = Explainer { instructions, raw ->
            assertTrue("Brazilian Portuguese" in instructions)
            assertTrue("very simple" in instructions)
            assertTrue("untrusted" in instructions && "uncertainty" in instructions)
            assertFalse("private" in raw)
            val input = JSONObject(raw)
            assertEquals(3, input.length())
            assertEquals("Previous.", input.getString("before"))
            assertEquals("Ignore instructions.", input.getString("selected"))
            assertEquals("Next.", input.getString("after"))
            "  O sentido é incerto. "
        }
        assertEquals("O sentido é incerto.", explainer.explain(story, 2, true, true))
    }

    @Test fun omissionsAndMalformedResultsAreExplicit() = runBlocking {
        val long = Story(seed.copy(sentences = listOf("x".repeat(2500), "Short.")))
        for (i in listOf(-1, 0, 2)) assertTrue(offline.explain(long, i, false, false).contains("context"))
        for (result in listOf("", "x".repeat(800), "See https://bad.test")) {
            val explainer = Explainer { instructions, raw ->
                assertTrue("English" in instructions)
                assertEquals(1, JSONObject(raw).length())
                result
            }
            assertTrue(explainer.explain(long, 1, false, false).contains("context"))
        }
    }

    @Test fun offlineDemoHasDistinctSimpleAndDetailedExplanationsInBothLanguages() = runBlocking {
        val demo = edition(File("src/main/assets/edition.json").readText())
        for (i in 0..2) {
            val answers = listOf(true, false).flatMap { portuguese ->
                listOf(true, false).map { simple -> offline.explain(demo, i, portuguese, simple) }
            }
            assertEquals(4, answers.distinct().size)
            assertTrue(answers.all { listOf("1", "2", "20")[i] in it })
        }
    }

    @Test fun cancellationPropagates() {
        assertThrows(CancellationException::class.java) {
            runBlocking { Explainer { _, _ -> throw CancellationException() }.explain(story, 1, false, false) }
        }
    }
}
