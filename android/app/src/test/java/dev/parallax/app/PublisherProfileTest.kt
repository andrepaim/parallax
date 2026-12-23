package dev.parallax.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class PublisherProfileTest {
    private val sentences = listOf(
        "O jornal é publicado no Brasil.",
        "We publish in Portuguese every day.",
        "O jornal pertence ao Grupo Vale.",
        "Our parent company is Rede Editora.",
        "O financiamento vem de assinaturas.",
        "Our editorial standards require two sources.",
        "Corrigimos erros na página original.",
        "Our sister publication is Metro News."
    )
    private val page = Article("https://example.org/about", "About us", "example.org", "2024-01-08", sentences)
    private fun parse(rows: String, article: Article = page) = runBlocking {
        researchPublisher(page.publisher, { listOf(article.url) }, { article }) { _, _ -> """{"findings":[$rows]}""" }
    }

    @Test fun `bilingual fields keep exact source passages and survive reopening`() {
        val values = listOf("Brasil", "Portuguese", "Grupo Vale", "Rede Editora", "assinaturas",
            "require two sources", "Corrigimos erros", "Metro News")
        val rows = PublisherField.entries.mapIndexed { index, field ->
            """{"field":"$field","value":"${values[index]}","page":0,"sentence":$index,"quote":"invented","url":"https://other.org"}"""
        }
        val result = parse(rows.joinToString())
        val story = Story(page, profiles = listOf(result))
        val restored = decodeStory(encodeStory(story)).profileFor(page.publisher)
        assertEquals(result, restored)
        assertEquals(sentences, result.findings.map { it.passage })
        assertEquals(values, result.findings.map { it.value })
        assertTrue(result.findings.all { it.url == page.url && it.date == page.publishedAt })
        assertNotNull(result.researchedAt)
    }

    @Test fun `unreadable web pages untrusted metadata and extracted text stay bounded`() = runBlocking {
        val read = mutableListOf<String>()
        val safe = page.url + "?token=private"
        val bad = listOf("file:///test", "http://127.0.0.1", "https://a:b@example.org", "https://example.local",
            "https://example.org/" + "x".repeat(1024))
        val result = researchPublisher(page.publisher, { query ->
            assertTrue(query.contains(page.publisher))
            assertFalse(query.contains("private"))
            bad + listOf(safe + "&utm_source=news", safe) + List(12) { "https://example.org/$it" }
        }, { url ->
            read += url
            when (url) {
                safe -> page.copy(url = url, sentences = sentences + List(50) { "x".repeat(500) } + "Overflow")
                "https://example.org/0" -> page.copy(restricted = true, title = "Secret")
                "https://example.org/1" -> page.copy(pasted = true, title = "Secret")
                "https://example.org/2" -> page.copy(url = "https://127.0.0.1/page", title = "Secret")
                "https://example.org/3" -> page.copy(publisher = "fake.org", title = "Secret")
                else -> throw IOException("Not HTML")
            }
        }) { instructions, input ->
            assertTrue(instructions.contains("untrusted"))
            assertFalse(Regex("private|Secret|Overflow").containsMatchIn(input))
            val pages = JSONObject(input).getJSONArray("pages")
            assertEquals(1, pages.length())
            val texts = pages.getJSONObject(0).getJSONArray("sentences")
            assertTrue((0 until texts.length()).sumOf { texts.getString(it).length } <= 4000)
            """{"findings":[{"field":"COUNTRY","value":"Brasil","page":0,"sentence":0}]}"""
        }
        assertEquals(6, read.size)
        assertEquals(safe, result.findings.single().url)
        assertNull(result[PublisherField.OWNER])
    }

    @Test fun `bad citations guesses and ambiguous fields remain unknown`() {
        val invalid = listOf("-1", "0.0", "\"0\"", "null", "true", "11", "4294967296")
            .joinToString { """{"field":"OWNER","value":"Grupo Vale","page":$it,"sentence":2}""" }
        val result = parse("""
            $invalid,
            {"field":"LANGUAGE","value":"Portuguese","page":0,"sentence":1},
            {"field":"COUNTRY","value":"Brasil","page":0,"sentence":"0"},
            {"field":"COUNTRY","value":"Brasil","page":0,"sentence":-1},
            {"field":"PARENT","value":"Grupo Vale","page":0,"sentence":2},
            {"field":"OWNER","value":"Grupo","page":0,"sentence":2},
            {"field":"FUNDING","value":"assinaturas","page":0,"sentence":4},
            {"field":"FUNDING","value":"financiamento","page":0,"sentence":4},
            {"field":"CORRECTIONS","value":"Correct within 24 hours","page":0,"sentence":6},
            {"field":"RATING","value":"Metro News","page":0,"sentence":7}
        """)
        assertEquals(PublisherField.LANGUAGE, result.findings.single().field)
    }

    @Test fun `publication country and language cannot swap roles`() {
        val publication = page.copy(sentences = listOf("We are published in Brazil.", "We are published in Portuguese."))
        assertThrows(IOException::class.java) {
            parse("""{"field":"COUNTRY","value":"Portuguese","page":0,"sentence":1},
                {"field":"LANGUAGE","value":"Brazil","page":0,"sentence":0}""", publication)
        }
    }

    @Test fun `an owner must be named as the current owner of this outlet`() {
        val row = """{"field":"OWNER","value":"Grupo Vale","page":0,"sentence":0}"""
        val external = page.copy(url = "https://records.org/list", publisher = "records.org")
        for (text in listOf("O jornal não pertence ao Grupo Vale.", "We are owned by Grupo Vale Media.",
            "The former owner was Grupo Vale.", "Another outlet is owned by Grupo Vale.",
            "Grupo Vale is an advertiser.", "Is this newspaper owned by Grupo Vale?")) {
            assertThrows(IOException::class.java) { parse(row, page.copy(sentences = listOf(text))) }
        }
        for (name in listOf("We are", "otherexample.org is", "example.org.fake is", "example.org is not")) {
            assertThrows(IOException::class.java) { parse(row, external.copy(sentences = listOf("$name owned by Grupo Vale."))) }
        }
        val other = parse(row, external.copy(sentences = listOf("Grupo Vale owns example.org.")))
        assertEquals(external.url, other[PublisherField.OWNER]?.url)
        val conflict = page.copy(sentences = listOf("We are owned by Grupo Vale.", "We are owned by Other Media."))
        assertThrows(IOException::class.java) {
            parse("""$row,{"field":"OWNER","value":"Other Media","page":0,"sentence":1}""", conflict)
        }
    }

    @Test fun `invalid publisher cancellation and empty research cannot create a profile`() {
        for (publisher in listOf("my paper", "localhost", "127.0.0.1", "example.org/story", "pub@example.org")) {
            assertThrows(IOException::class.java) {
                runBlocking { researchPublisher(publisher, { error("search") }, { error("fetch") }) { _, _ -> error("complete") } }
            }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking {
                researchPublisher(page.publisher, { listOf(page.url) }, { throw CancellationException() }) { _, _ -> error("complete") }
            }
        }
        assertThrows(IOException::class.java) { parse("") }
        assertThrows(IOException::class.java) { parse("bad json") }
        assertThrows(IOException::class.java) { parse("x".repeat(16_001)) }
        assertThrows(IOException::class.java) { parse("{}", page.copy(restricted = true)) }
    }

    @Test fun `offline owner overlap uses distinct named publishers and only direct documented ownership`() {
        val story = edition(File("src/main/assets/edition.json").readText())
        val first = story.seed.publisher
        val second = story.sources.first().publisher
        assertEquals("Harbor Press Group", story.sharedOwner(first, second))
        assertNull(story.sharedOwner(first, first))
        assertNull(story.sharedOwner(first, story.sources[1].publisher))
        assertNull(story.copy(profiles = null).sharedOwner(first, second))
        val profiles = story.profiles!!.map { profile ->
            profile.copy(findings = profile.findings.filterNot { it.field == PublisherField.OWNER })
        }
        assertNull(story.copy(profiles = profiles).sharedOwner(first, second))
    }
}
