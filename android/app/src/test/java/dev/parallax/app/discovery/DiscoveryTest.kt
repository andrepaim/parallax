package dev.parallax.app.discovery

import dev.parallax.app.Article
import dev.parallax.app.Relation
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class DiscoveryTest {
    private val seed = Article("https://seed.example/news", "Council approves bridge repairs", "seed.example", "2026-12-22", listOf(
        "The council approved bridge repairs on Tuesday.",
        "The works will cost three million dollars.",
        "Construction will begin next month."
    ))
    private val source = seed.copy(url = "https://other.example/article", publisher = "other.example")

    @Test fun removesTrackingButPreservesArticleIdentity() {
        assertEquals("https://example.com/read?id=7", PublicWeb.cleanUrl("https://example.com/read?id=7&utm_source=mail&fbclid=abc#comments").toString())
        assertEquals("https://example.com/read", PublicWeb.cleanUrl("http://example.com/read").toString())
    }

    @Test fun rejectsUnsafeUrlForms() {
        listOf("file:///etc/passwd", "http://localhost/x", "http://host.internal/", "https://user:pass@example.com/", "https://example.com:8443/", "http://127.0.0.1/", "http://[::1]/", "http://169.254.169.254/latest/meta-data/").forEach { url ->
            try { PublicWeb.cleanUrl(url); fail("Accepted $url") } catch (_: IOException) { }
        }
    }

    @Test fun dnsRejectsPrivateReservedAndTransitionAddresses() {
        listOf("0.0.0.0", "10.1.2.3", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1", "192.168.1.1", "192.0.2.1", "198.18.0.1", "198.51.100.2", "203.0.113.1", "224.0.0.1", "255.255.255.255", "::1", "fe80::1", "fc00::1", "2001:db8::1", "2002:7f00:1::1").forEach {
            assertFalse(it, PublicWeb.isPublic(InetAddress.getByName(it)))
        }
        assertTrue(PublicWeb.isPublic(InetAddress.getByName("8.8.8.8")))
        assertTrue(PublicWeb.isPublic(InetAddress.getByName("192.0.66.71")))
        assertTrue(PublicWeb.isPublic(InetAddress.getByName("192.0.78.143")))
        assertFalse(PublicWeb.isPublic(InetAddress.getByName("192.0.0.1")))
        assertTrue(PublicWeb.isPublic(InetAddress.getByName("2606:4700:4700::1111")))
    }

    @Test fun publisherGroupsSubdomainsAndBbcAliases() {
        assertEquals(PublicWeb.publisher("https://news.bbc.co.uk/a"), PublicWeb.publisher("https://www.bbc.com/b"))
        assertEquals("example.co.uk", PublicWeb.publisher("https://news.example.co.uk/a"))
    }

    @Test fun queryIsBoundedAndRequestsIndependentSameEventReports() {
        val query = Discovery.query(seed.copy(sentences = listOf("x".repeat(1000))))
        assertTrue(query.length <= 500)
        assertTrue(query.contains("exact event"))
        assertTrue(query.contains("no reprints"))
        assertTrue(query.contains(seed.url))
    }

    @Test fun portugueseSeedUsesPortugueseDiscovery() {
        val query = Discovery.query(seed.copy(title = "Brasil anuncia verba para uma nova ponte"))
        assertTrue(query.startsWith("Encontre até 8"))
        assertTrue(query.length <= 500)
    }

    @Test fun longUrlsCannotDisplaceEventDetailsOrExposeQuerySecrets() {
        val query = Discovery.query(seed.copy(
            url = "https://seed.example/" + "long-article-path-".repeat(80) + "?access_token=private-token&session=private-session#private-fragment",
        ))
        assertTrue(query.length <= 500)
        assertTrue(query.contains(seed.title))
        assertTrue(query.contains(seed.sentences.first()))
        assertTrue(query.contains("seed.example"))
        assertFalse(query.contains("private-"))
        assertFalse(query.contains("access_token"))
        assertFalse(query.contains("session="))
    }

    @Test fun evenShortUrlsNeverSendQueryParametersToSearch() {
        val query = Discovery.query(seed.copy(url = "https://seed.example/read?key=secret&id=17"))
        assertTrue(query.contains("https://seed.example/read"))
        assertFalse(query.contains("secret"))
        assertFalse(query.contains("?"))
    }

    @Test(expected = IOException::class)
    fun fractionalIndicesCannotBeSilentlyRounded() {
        Discovery.groundedStory(seed, listOf(seed), """{"matches":[{"sourceIndex":0.99,"exactEvent":false,"independent":false}],"claims":[]}""")
    }

    @Test fun verbatimSentenceReferencesAreRemappedAfterEventRejection() {
        val response = """{"matches":[{"sourceIndex":0,"exactEvent":false,"independent":true},{"sourceIndex":1,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}],"claims":[{"seedSentence":1,"evidence":[{"sourceIndex":1,"sentenceIndex":1,"relation":"AGREES"}]}]}"""
        val accepted = source.copy(publisher = "third.example")
        val story = Discovery.groundedStory(seed, listOf(source, accepted), response)
        assertEquals(listOf(accepted), story.sources)
        assertEquals(1, story.claims.single().sentenceIndex)
        assertEquals(0, story.claims.single().evidence.single().articleIndex)
        assertEquals(seed.sentences[1], story.sources[0].sentences[story.claims[0].evidence[0].sentenceIndex!!])
    }

    @Test fun rejectsInventedEvidenceIndices() {
        val response = validResponse.replace("\"sentenceIndex\":1", "\"sentenceIndex\":999")
        expectInvalid(response)
    }

    @Test fun rejectsUnsupportedRelationsAndMissingSupportingPassages() {
        expectInvalid(validResponse.replace("AGREES", "TRUE"))
        expectInvalid(validResponse.replace("\"sentenceIndex\":1", "\"sentenceIndex\":null"))
    }

    @Test fun eventTangentsAndReprintsCannotSupplyClaims() {
        for (rejected in listOf(validResponse.replace("\"exactEvent\":true", "\"exactEvent\":false"), validResponse.replace("\"independent\":true", "\"independent\":false"))) {
            val story = Discovery.groundedStory(seed, listOf(source), rejected)
            assertTrue(story.sources.isEmpty())
            assertTrue(story.claims.isEmpty())
        }
    }

    @Test fun missingEvidenceIsUnclearRatherThanInventedAbsence() {
        val second = source.copy(publisher = "third.example")
        val response = validResponse.replace("}],\"claims\"", "},{\"sourceIndex\":1,\"exactEvent\":true,\"independent\":true,\"seedSentence\":0,\"sourceSentence\":0}],\"claims\"")
        val story = Discovery.groundedStory(seed, listOf(source, second), response)
        assertEquals(Relation.UNCLEAR, story.claims.single().evidence[1].relation)
        assertNull(story.claims.single().evidence[1].sentenceIndex)
    }

    private fun expectInvalid(response: String) {
        try { Discovery.groundedStory(seed, listOf(source), response); fail("Invalid model evidence accepted") }
        catch (_: IOException) { }
    }

    private val validResponse = """{"matches":[{"sourceIndex":0,"exactEvent":true,"independent":true,"seedSentence":0,"sourceSentence":0}],"claims":[{"seedSentence":1,"evidence":[{"sourceIndex":0,"sentenceIndex":1,"relation":"AGREES"}]}]}"""
}
