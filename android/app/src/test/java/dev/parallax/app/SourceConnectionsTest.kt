package dev.parallax.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SourceConnectionsTest {
    private fun report(name: String, vararg sentences: String) =
        Article("https://example.org/$name", "News", name, "", sentences.toList())

    private fun pair(first: String, second: String) =
        Story(report("Metro Ledger", first), listOf(report("Harbor Post", second))).sourceConnections()

    @Test fun `sample credits are directional with a single exact example from the citing report`() {
        val sample = edition(File("src/main/assets/edition.json").readText()).copy(notes = emptyList())
        val link = sample.sourceConnections().single()
        assertEquals(ConnectionKind.CITATION, link.kind)
        assertEquals(sample.sources.first(), link.first)
        assertEquals("The six-month trial will cost $2 million, according to the Harbor Post.", link.firstPassage)
        assertEquals(sample.seed, link.second)
        assertNull(link.secondPassage)
    }

    @Test fun `publisher domains and common names work with Portuguese and English attribution`() {
        val first = report("local.com.br", "Segundo a BBC, a medida foi aprovada.")
        val second = report("bbc.com", "The measure passed, local.com.br reports.")
        val links = Story(first, listOf(second)).sourceConnections()
        assertEquals(listOf(first, second), links.map { it.first })
        assertEquals(listOf(second, first), links.map { it.second })
        assertTrue(links.all { it.kind == ConnectionKind.CITATION })
    }

    @Test fun `agency aliases and bylines need an attributable passage in each report`() {
        val pt = "Com informações da Associated Press."
        val en = "LONDON (AP) — The first buses arrived early."
        val finding = pair(pt, en).single()
        assertEquals(ConnectionKind.SHARED_CREDIT, finding.kind)
        assertEquals("Associated Press", finding.agency)
        assertEquals(pt, finding.firstPassage)
        assertEquals(en, finding.secondPassage)
        assertEquals("Reuters", pair("Reuters reported a delay.", "De acordo com a Reuters, houve um atraso.").single().agency)
        assertEquals("Lusa", pair("Segundo a agência Lusa, houve um atraso.", "A Lusa informou que não há previsão.").single().agency)
    }

    @Test fun `mentions substrings and different agencies do not establish a connection`() {
        val credit = "According to Reuters, the measure passed."
        for (text in listOf("Harbor Post hosted a party for Reuters.", "According to the Harbor Post Office, it closed.",
            "According to the Reuters Institute, trust has declined.", "ThomsonReuters reported earnings.",
            "Thomson Reuters reported earnings.", "This was not reported by Reuters.", "Reuters reports were filed.",
            "By Reuters Institute researchers.", "Segundo a AFP, haverá um atraso.", "Officials compared AP courses with local curricula.")) {
            assertTrue(text, pair(text, credit).isEmpty())
        }
        val seed = report("time.com", "Officials announced a date.")
        val other = report("news.com", "According to time.com.fake, voters agreed.", "Time reports were filed.")
        assertTrue(Story(seed, listOf(other), notes = listOf("news.com cites time.com")).sourceConnections().isEmpty())
    }

    @Test fun `short publisher labels and ambiguous domain brands are not invented citations`() {
        val first = report("AB", "Segundo o G1, o projeto foi aprovado.")
        val other = report("globo.com", "According to , the vote was unanimous.")
        assertTrue(Story(first, listOf(other)).sourceConnections().isEmpty())
    }

    @Test fun `substantial phrase matches preserve both saved sentences across punctuation and case`() {
        val phrase = "Os motoristas receberam treinamento especial para orientar os passageiros durante os primeiros dias de operação"
        val first = "$phrase, informou o prefeito."
        val second = "Na sexta, ${phrase.lowercase().replace("especial", "especial,")} em julho."
        val finding = pair(first, second).single()
        assertEquals(ConnectionKind.WORDING, finding.kind)
        assertEquals(first, finding.firstPassage)
        assertEquals(second, finding.secondPassage)
    }

    @Test fun `short generic repetitive quoted and boilerplate passages are not overlap`() {
        for (text in listOf("The council approved free fares for Saturday buses.", "Free bus rides ".repeat(15),
            "“Passengers will receive detailed instructions from trained staff during the first weeks of the pilot.”",
            "Subscribe to receive complete coverage of all the latest breaking news and important updates every morning.",
            "Assine para receber todos os detalhes sobre as notícias mais importantes da sua cidade todos os dias.")) {
            assertTrue(text, pair(text, text).isEmpty())
        }
    }

    @Test fun `restricted articles and excluded duplicates never supply evidence`() {
        val credit = "Reuters reported that voting had ended."
        val seed = report("Hidden", credit).copy(restricted = true)
        val first = report("Daily", credit)
        val second = report("Post", credit)
        val story = Story(seed, listOf(first, second), notes = listOf("Other: substantially duplicated text was excluded."))
        val link = story.sourceConnections().single()
        assertEquals(first, link.first)
        assertEquals(second, link.second)
        assertTrue(story.copy(sources = listOf(first, second.copy(restricted = true))).sourceConnections().isEmpty())
    }

    @Test fun `only distinct publishers with readable in-budget sentences participate`() {
        val credit = "According to Reuters, voting has ended."
        val seed = report("Daily", credit)
        val other = report("Post", credit)
        val ignored = listOf(seed.copy(publisher = "DAILY"), other.copy(sentences = List(80) { "Test." } + credit),
            other.copy(sentences = List(10) { "x".repeat(1000) } + credit), other.copy(sentences = listOf(" ")),
            other.copy(sentences = listOf(credit + "x".repeat(2000))))
        assertTrue(ignored.all { Story(seed, listOf(it)).sourceConnections().isEmpty() })
        assertTrue(Story(seed, List(8) { report("Test $it", "Some text.") } + other).sourceConnections().isEmpty())
    }
}
