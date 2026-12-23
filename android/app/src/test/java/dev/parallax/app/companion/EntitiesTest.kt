package dev.parallax.app.companion

import dev.parallax.app.Article
import dev.parallax.app.Detail
import dev.parallax.app.EntityHint
import dev.parallax.app.Story
import dev.parallax.app.edition
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EntitiesTest {
    private fun article(vararg sentences: String) = Article("", "", "", "", sentences.toList())
    private fun surfaces(story: Story, entity: Entity) = entity.mentions.map {
        story.seed.sentences[it.sentenceIndex].substring(it.start, it.end)
    }

    @Test fun demoLinksAgencyToSavedReportingAndLeavesClaimCentersAvailable() {
        val demo = edition(File("src/main/assets/edition.json").readText())
        val entities = entityIndex(demo)
        val agency = entities.single { it.name == "Harbor Transit" }
        assertEquals("Organization", agency.kind)
        assertEquals(listOf("Harbor Transit"), surfaces(demo, agency))
        assertEquals(listOf(Detail(1, 3)), agency.related)
        for (mention in entities.flatMap { it.mentions }) {
            if (mention.sentenceIndex == 0) continue
            val center = demo.seed.sentences[mention.sentenceIndex].length / 2
            assertFalse(center in mention.start until mention.end)
        }
    }

    @Test fun portugueseNamesAndAcronymsUseOriginalOffsets() {
        val story = Story(article("📰 Ana da Silva falou em São Paulo sobre o Banco Central (BC).",
            "Silva citou o BC, a inflação e a taxa de juros."))
        val entities = entityIndex(story).associateBy { it.name }
        val ana = entities.getValue("Ana da Silva")
        assertEquals("Person", ana.kind)
        assertEquals(listOf("Ana da Silva", "Silva"), surfaces(story, ana))
        assertEquals("Place", entities.getValue("São Paulo").kind)
        val bank = entities.getValue("Banco Central")
        assertEquals("Organization", bank.kind)
        assertEquals(listOf("Banco Central", "BC", "BC"), surfaces(story, bank))
        assertFalse("BC" in entities)
        assertEquals("Concept", entities.getValue("inflação").kind)
        assertEquals("Concept", entities.getValue("taxa de juros").kind)
    }

    @Test fun onlyExactCompleteUnambiguousFormsBecomeLinks() {
        val story = Story(article("Harbor Transit (HT) will expand. HT's plans include HT.",
            "XHT, HT2, HT_X, ht and HT-based services."), listOf(
            article("XHT.", "", "HT backs Harbor Transit."), article("HT2 and ht.", "Harbor Transit.")))
        val transit = entityIndex(story).single { it.name == "Harbor Transit" }
        assertEquals("Organization", transit.kind)
        assertEquals(listOf("Harbor Transit", "HT", "HT", "HT"), surfaces(story, transit))
        assertEquals(listOf(Detail(0, 2), Detail(1, 1)), transit.related)
    }

    @Test fun sharedSurnameIsSkippedEvenIfConflictOnlyOccursInAnotherSource() {
        val story = Story(article("Alice Jones spoke. Jones declined."), listOf(
            article("Bob Jones left.", "Jones reported.", "Alice Jones replied.")))
        val entity = entityIndex(story).single()
        assertEquals(listOf("Alice Jones"), surfaces(story, entity))
        assertEquals(listOf(Detail(0, 2)), entity.related)
    }

    @Test fun hintsRefineLocalLabelsWithoutInventingOrOverlappingText() {
        val story = Story(article("Green Valley adopted a carbon levy. GV debated the levy in Paris."),
            entities = listOf(EntityHint("Green Valley", listOf("GV"), "Place"),
                EntityHint("Valley", emptyList(), "Person"), EntityHint("carbon levy", listOf("levy"), "Concept"),
                EntityHint("Fiction", listOf("Paris"), "Person")))
        val entities = entityIndex(story)
        assertEquals(listOf("Green Valley", "carbon levy", "Paris"), entities.map { it.name })
        assertEquals("Place", entities.first().kind)
        assertEquals(listOf("Green Valley", "GV"), surfaces(story, entities.first()))
        assertEquals(listOf("carbon levy", "levy"), surfaces(story, entities[1]))
    }

    @Test fun sharedAliasDoesNotBecomeAThirdEntity() {
        val story = Story(article("Harbor Transit and Hill Transit share initials.", "HT operates here."),
            entities = listOf("Harbor Transit", "Hill Transit").map { EntityHint(it, listOf("HT"), "Organization") })
        assertEquals(listOf("Harbor Transit", "Hill Transit"), entityIndex(story).map { it.name })
        assertTrue(entityIndex(story).all { it.mentions.size == 1 })
    }

    @Test fun acronymDoesNotNeedAnExpansionAndConceptsKeepTheirCasing() {
        val story = Story(article("AI is changing.", "Climate Change affects cities."))
        val entities = entityIndex(story)
        assertEquals("AI", entities.first().name)
        assertEquals("Concept", entities.last().kind)
        assertEquals(listOf("Climate Change"), surfaces(story, entities.last()))
    }

    @Test fun missingEntitiesLeaveOriginalUntouched() {
        assertTrue(entityIndex(Story(article("It is sunny today."))).isEmpty())
        assertTrue(entityIndex(Story(article(), listOf(article("Harbor Transit.")))).isEmpty())
    }

    @Test fun legalSuffixCannotBecomePartOfAnAbbreviatedName() {
        val story = Story(article("O Banco Central (BC) relatou um incidente com chaves Pix da Neon Pagamentos S.A."))
        val entities = entityIndex(story)
        assertEquals("Organization", entities.single { it.name == "Neon Pagamentos" }.kind)
        assertEquals(listOf("Pix"), surfaces(story, entities.single { it.kind == "Concept" }))
    }
}
