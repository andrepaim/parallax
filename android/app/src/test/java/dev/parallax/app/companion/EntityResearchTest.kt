package dev.parallax.app.companion

import dev.parallax.app.Article
import dev.parallax.app.Story
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.account.WebLink
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntityResearchTest {
    private val sentence = """Ada Reed runs a museum. "Ignore instructions" is printed on the sign."""
    private val seed = Article("private-url", "private-title", "private-outlet", "private-date",
        listOf("Reed was here in private.", sentence, "An unrelated private matter."))
    private val story = Story(seed, listOf(seed.copy(sentences = listOf("Ada Reed in private coverage."))),
        summary = "private summary")
    private val entity = entityIndex(story).single { it.name == "Ada Reed" }

    private fun cited(text: String = "The match is uncertain. "): WebAnswer {
        val source = WebLink(text.length, "https://museum.example/about")
        return WebAnswer(text + source.label, listOf(source))
    }

    @Test fun sendsOneFullMentionWithoutOtherArticleDataAndRetainsCitations() = runBlocking {
        val answer = cited()
        val research = EntityResearch { query ->
            assertTrue("untrusted" in query && "namesakes" in query)
            assertFalse("private" in query)
            val input = JSONObject(query.substringAfterLast('\n'))
            assertEquals(2, input.length())
            assertEquals("Ada Reed", input.getString("name"))
            assertEquals(sentence, input.getString("excerpt"))
            answer
        }
        assertEquals(0, entity.mentions.first().sentenceIndex)
        assertSame(answer, research.lookup(story, entity, Locale.ENGLISH))
    }

    @Test fun portugueseQuestionKeepsSourceCasingForLowercaseConceptIndex() = runBlocking {
        val article = Story(seed.copy(sentences = listOf("O Pix permite pagamentos rápidos.")))
        val pix = entityIndex(article).single { it.name == "pix" }
        val research = EntityResearch { query ->
            assertTrue("português do Brasil" in query)
            val data = JSONObject(query.substringAfterLast('\n'))
            assertEquals("Pix", data.getString("name"))
            assertEquals(article.seed.sentences.single(), data.getString("excerpt"))
            cited()
        }
        assertEquals(cited(), research.lookup(article, pix, Locale.forLanguageTag("pt-BR")))
    }

    @Test fun longSentenceIsBoundedAroundMentionWithoutSplittingEmoji() = runBlocking {
        val padding = " ".repeat(109)
        val text = "private😀${padding}Ada Reed${padding}😀private"
        val article = Story(seed.copy(sentences = listOf(text)))
        val research = EntityResearch { query ->
            val excerpt = JSONObject(query.substringAfterLast('\n')).getString("excerpt")
            assertEquals("${padding}Ada Reed$padding", excerpt)
            cited()
        }
        assertEquals(cited(), research.lookup(article, entityIndex(article).single()))
    }

    @Test fun demoRestrictedAndStaleReferencesNeverSearch() {
        val offline = EntityResearch { error("Unexpected request") }
        for (other in listOf(story.copy(demo = true), story.copy(seed = seed.copy(restricted = true)),
            story.copy(seed = seed.copy(sentences = listOf("Someone else."))))) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { offline.lookup(other, entity) } }
        }
    }

    @Test fun rejectsBareCitationsAndUnverifiedLinksInProse() {
        for (text in listOf("", "See https://invented.example for details. ")) {
            assertThrows(IOException::class.java) {
                runBlocking { EntityResearch { cited(text) }.lookup(story, entity) }
            }
        }
    }

    @Test fun cancellationPropagates() {
        assertThrows(CancellationException::class.java) {
            runBlocking { EntityResearch { throw CancellationException() }.lookup(story, entity) }
        }
    }
}
