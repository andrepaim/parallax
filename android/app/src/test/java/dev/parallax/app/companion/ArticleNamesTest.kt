package dev.parallax.app.companion

import dev.parallax.app.Article
import dev.parallax.app.Detail
import dev.parallax.app.EntityHint
import dev.parallax.app.Story
import dev.parallax.app.discovery.ArticleText
import org.junit.Assert.*
import org.junit.Test

class ArticleNamesTest {
    private fun article(vararg texts: String) = Article("", "", "", "", texts.toList())
    private fun names(vararg texts: String) = entityIndex(Story(article(*texts))).associate { it.name to it.kind }
    private fun spans(story: Story, entity: Entity) = entity.mentions.map {
        story.seed.sentences[it.sentenceIndex].substring(it.start, it.end)
    }

    @Test fun separatesCompanyRolesAndPeopleInBothLanguages() {
        val story = Story(article("OpenAI CEO Sam Altman met Prime Minister Keir Starmer in London.",
            "Starmer and Altman spoke.", "A ministra Marina Silva ouviu o presidente do Banco Central."))
        val found = entityIndex(story).associateBy { it.name }
        assertEquals("Organization", found["OpenAI"]?.kind)
        assertEquals("Organization", found["Banco Central"]?.kind)
        assertEquals("Person", found["Marina Silva"]?.kind)
        assertEquals(listOf("Sam Altman", "Altman"), spans(story, found.getValue("Sam Altman")))
        assertEquals(listOf("Keir Starmer", "Starmer"), spans(story, found.getValue("Keir Starmer")))
        assertEquals(setOf("OpenAI", "Sam Altman", "Keir Starmer", "London", "Marina Silva", "Banco Central"), found.keys)
    }

    @Test fun recognizesCompaniesWithEvidenceAndCountriesOutsideTheOldShortlist() {
        val found = names("Segundo a Petrobras, o Ibama autorizou a obra em Belém.",
            "A Petrobras e o Ibama foram procurados.", "Microsoft and Apple invested in Argentina.",
            "Apple issued a statement.", "Executives visited Portugal and Japan.")
        for (company in listOf("Petrobras", "Ibama", "Microsoft", "Apple")) assertEquals(company,"Organization", found[company])
        for (country in listOf("Argentina", "Portugal", "Japan")) assertEquals(country,"Place", found[country])
    }

    @Test fun preservesOriginalUnicodeAndGroupsParentheticalShortFormsAcrossReports() {
        val story = Story(article("🗞️ A Organização\u00a0Mundial da Saúde (OMS) publicou os dados.",
            "A OMS citou a Organização Mundial da Saúde."), listOf(article("A OMS emitiu uma nota.")))
        val agency = entityIndex(story).single()
        assertEquals("Organization", agency.kind)
        assertEquals(listOf("Organização\u00a0Mundial da Saúde", "OMS", "OMS", "Organização Mundial da Saúde"), spans(story, agency))
        assertEquals(listOf(Detail(0, 0)), agency.related)
        assertNotNull(agency.contextMention(story))
    }

    @Test fun initialsApostrophesAndDottedAcronymsHaveExactOffsets() {
        val story = Story(article("Dr. J. K. O’Neill spoke to the U.S. Department of Justice (DOJ).",
            "O’Neill’s lawyer thanked the DOJ."))
        val found = entityIndex(story).associateBy { it.name }
        assertEquals(listOf("J. K. O’Neill", "O’Neill"), spans(story, found.getValue("J. K. O’Neill")))
        assertEquals(listOf("U.S. Department of Justice", "DOJ", "DOJ"),
            spans(story, found.getValue("U.S. Department of Justice")))
    }

    @Test fun separatesAdjacentNamesWhenComparisonHintsAreMoreSpecific() {
        val story = Story(article("At Northwind Taylor Reed spoke.", "Reed returned to Northwind."),
            entities = listOf(EntityHint("Northwind", emptyList(), "Organization"),
                EntityHint("Taylor Reed", emptyList(), "Person")))
        val result = entityIndex(story)
        assertEquals(listOf("Northwind", "Taylor Reed"), result.map { it.name })
        assertEquals(listOf("Taylor Reed", "Reed"), spans(story, result.last()))
        assertEquals(2, result.first().mentions.size)
    }

    @Test fun wireLabelsUrlsEmailAndRestrictedTextStayUnlinked() {
        assertTrue(names("BREAKING NEWS: READ MORE HERE.", "LEIA MAIS: VEJA TAMBÉM.",
            "Leia Mais: Veja Também. Read More. Breaking News.",
            "São os detalhes. On Friday, June 6.", "O governo afirmou que houve mudanças.").isEmpty())
        val story = Story(article("Maya Chen spoke. Read https://news.example/Chen or email Chen@NASA.gov.",
            "Follow @Chen or visit www.example.com/NASA."), listOf(article("Chen spoke.").copy(restricted = true)))
        val person = entityIndex(story).single()
        assertEquals(listOf("Maya Chen"), spans(story, person))
        assertTrue(person.related.isEmpty())
        assertTrue(entityIndex(story.copy(seed = story.seed.copy(restricted = true))).isEmpty())
    }

    @Test fun unambiguousAliasStillNeedsARealNameInTheArticle() {
        val story = Story(article("A repórter Ana Costa chegou.", "Costa falou com a diretoria."),
            listOf(article("O diretor Bruno Costa respondeu.")))
        assertEquals(listOf("Ana Costa"), spans(story, entityIndex(story).single()))
        val hinted = Story(article("Lula falou.", "Luiz Inácio Lula da Silva discursou no Brasil."),
            entities = listOf(EntityHint("Luiz Inácio Lula da Silva", listOf("Lula"), "Person")))
        val person = entityIndex(hinted).first()
        assertEquals(listOf("Lula", "Luiz Inácio Lula da Silva"), spans(hinted, person))
        assertEquals(1, person.contextMention(hinted)?.sentenceIndex)
    }

    @Test fun pastedArticleKeepsPersonalInitialsAndAgencyNamesTogether() {
        val sentences = listOf(
            "Dr. J. K. O’Neill spoke to the U.S. Department of Justice (DOJ) about the decision.",
            "The DOJ confirmed the appointment after a meeting with officials from across the U.S.",
            "The department will publish its final decision after the public consultation ends next month."
        )
        val story = Story(ArticleText.pasted("https://news.example/story", "Decision", sentences.joinToString(" ")))
        assertEquals(sentences, story.seed.sentences)
        val names = entityIndex(story).associateBy { it.name }
        assertEquals("Person", names["J. K. O’Neill"]?.kind)
        assertEquals(listOf("U.S. Department of Justice", "DOJ", "DOJ"),
            spans(story, names.getValue("U.S. Department of Justice")))
    }

    @Test fun decomposedAccentsAndStraightApostrophesMatchWithoutChangingOffsets() {
        val story = Story(article("A repórter Andre\u0301a D’Ávila voltou.", "Andréa D'Ávila chegou."))
        val person = entityIndex(story).single()
        assertEquals(listOf("Andre\u0301a D’Ávila", "Andréa D'Ávila"), spans(story, person))
        assertEquals(0, person.contextMention(story)?.sentenceIndex)
    }

    @Test fun parentheticalAcronymIsEvidenceOnlyWhenInitialsMatch() {
        val story = Story(article("The International Monetary Fund (IMF) published its findings.",
            "The IMF welcomed the news.", "A deputada Ana Matos (PT) não comentou."))
        val result = entityIndex(story).associateBy { it.name }
        val fund = result.getValue("International Monetary Fund")
        assertEquals("Organization", fund.kind)
        assertEquals(listOf("International Monetary Fund", "IMF", "IMF"), spans(story, fund))
        assertEquals("Person", result["Ana Matos"]?.kind)
        assertEquals(1, result["Ana Matos"]?.mentions?.size)
    }

    @Test fun mediaOutletsLandmarksAndStatesAreNotPeople() {
        val result = names("The New York Times reported from Buckingham Palace.",
            "A CNN Brasil ouviu moradores de Minas Gerais e Santa Catarina.")
        assertEquals("Organization", result["New York Times"])
        assertEquals("Organization", result["CNN Brasil"])
        for (place in listOf("Buckingham Palace", "Minas Gerais", "Santa Catarina")) {
            assertEquals(place, "Place", result[place])
        }
    }

    @Test fun personalSuffixIsNotAnAlias() {
        val story = Story(article("Martin Luther King Jr. attended.", "King returned."))
        val person = entityIndex(story).first()
        assertEquals(listOf("Martin Luther King Jr", "King"), spans(story, person))
    }

    @Test fun vectorwireArticleRecognizesBothCompanyMentionsEvenWithPartialComparisonHints() {
        val seed = article(
            "In his first interview since reinstatement, Jensen Huang says Nvidia will be a frontier AI model company — and will rent, not sell, chips where questions exist.",
            "Nvidia is going to be a frontier AI model company, chief executive Jensen Huang said in an interview released Tuesday, his first since the board reinstated him — staking its next act on open models partners post-train into specialized systems1,2."
        ).copy(title = "Huang: Nvidia Will Now Be a Frontier AI Model Company", publisher = "vectorwire.ai")
        for (hints in listOf(emptyList(), listOf(EntityHint("Jensen Huang", listOf("Huang"), "Person")))) {
            val story = Story(seed, entities = hints)
            val result = entityIndex(story).associateBy { it.name }
            assertEquals(mapOf("Jensen Huang" to "Person", "Nvidia" to "Organization", "AI" to "Concept"),
                result.mapValues { it.value.kind })
            for (entity in result.values) {
                assertEquals(listOf(entity.name, entity.name), spans(story, entity))
                assertEquals(listOf(0, 1), entity.mentions.map { it.sentenceIndex })
            }
        }
    }

    @Test fun companyDescriptionsWorkWithoutACompanyDictionary() {
        assertEquals("Organization", names("Northwind will now be a software company.")["Northwind"])
        assertEquals("Organization", names("Contoso is going to be a private firm.")["Contoso"])
        assertEquals("Organization", names("A Ventos será uma empresa de tecnologia.")["Ventos"])
        assertEquals("Organization", names("News from Acme.", "Acme is a firm based in London.")["Acme"])
        assertEquals("Concept", names("Os modelos de IA evoluíram.")["IA"])
        assertEquals(mapOf("Jordan Smith" to "Person"), names("Taylor will be a company director.", "Robin is going to visit a company.",
            "Jordan Smith is a company spokesperson.", "O projeto ia mudar."))
    }

    @Test fun technicalAbbreviationsPreferFullTermsWhenPresent() {
        val story = Story(article("AI and artificial intelligence.", "A IA e a inteligência artificial."))
        val result = entityIndex(story).associateBy { it.name }
        assertEquals(setOf("artificial intelligence", "inteligência artificial"), result.keys)
        assertEquals(listOf("AI", "artificial intelligence"), spans(story, result.getValue("artificial intelligence")))
        assertEquals(listOf("IA", "inteligência artificial"), spans(story, result.getValue("inteligência artificial")))
    }
}
