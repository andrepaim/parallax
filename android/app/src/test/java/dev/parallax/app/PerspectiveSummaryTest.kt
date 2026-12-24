package dev.parallax.app

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class PerspectiveSummaryTest {
    private val demo get() = edition(File("src/main/assets/edition.json").readText())
    private val empty = Perspectives(emptyList(), emptyList(), emptyList(), emptyList())
    private val seed = Article("", "Votação", "Jornal", "", listOf("A obra começa amanhã."))
    private val source = Article("", "Prazo", "Diário", "", listOf("A obra pode começar amanhã."))

    @Test fun sampleSelectionsResolveToOriginalTextAcrossAllFiveViews() {
        val story = demo
        val findings = requireNotNull(story.perspectives)
        assertTrue(story.sources.all { it.title.isNotBlank() && it.title != it.publisher })
        assertEquals(listOf(-1, 0, 1, 2), findings.headlines.map { it.articleIndex })
        findings.headlines.forEach { assertTrue(it.phrase in story.passage(PassageRef(it.articleIndex, -1))!!) }
        assertEquals(setOf(Angle.ECONOMIC, Angle.SOCIAL, Angle.POLITICAL, Angle.ENVIRONMENTAL, Angle.LEGAL),
            findings.frames.map { it.angle }.toSet())
        findings.frames.forEach { assertNotNull(story.passage(it.ref)) }
        assertEquals(VoiceMode.entries.toSet(), findings.voices.map { it.mode }.toSet())
        findings.voices.forEach { assertTrue(it.name in story.passage(it.ref)!!) }
        assertEquals(Wording.entries.toSet(), findings.language.map { it.wording }.toSet())
        findings.language.forEach { assertTrue(it.phrase in story.passage(it.ref)!!) }

        val insights = story.perspectiveSummary()
        assertEquals(listOf("Common ground", "Differences", "Prominent angles", "Voice in one report", "Uncertainty"),
            insights.map { it.title })
        assertTrue(insights.all { it.references.isNotEmpty() && it.references.all { ref -> story.passage(ref) != null } })
        assertEquals(listOf(PassageRef(-1, 1), PassageRef(0, 1)), insights[0].references)
        assertTrue("Metro Ledger" in insights[0].text)
        assertEquals(listOf(PassageRef(-1, 0), PassageRef(1, 0)), insights[1].references)
        assertTrue("differs from" in insights[1].text)
        assertTrue("Mia Chen" in insights[3].text)
        assertTrue("20%" in insights[4].text)
    }

    @Test fun qualificationsAndSpeculationKeepTheirMeaningAndLanguage() {
        val ref = PassageRef(0, 0)
        val story = Story(seed, listOf(source), listOf(Claim(0, listOf(Evidence(0, 0, Relation.QUALIFIES)))),
            perspectives = empty.copy(language = listOf(LanguageFinding("pode começar", Wording.SPECULATION, ref))))
        val insights = story.perspectiveSummary()
        assertEquals(listOf("Differences", "Uncertainty"), insights.map { it.title })
        assertEquals(listOf(PassageRef(-1, 0), ref), insights.first().references)
        assertTrue("Diário adds context to" in insights.first().text)
        assertTrue(seed.sentences.single() in insights.first().text)
        assertTrue("pode começar" in insights.last().text)
        assertEquals(listOf(ref), insights.last().references)
    }

    @Test fun missingUncertainAndInvalidReferencesCannotSupplyAClaimOrWordingExample() {
        val story = Story(seed, listOf(source), perspectives = empty.copy(language = listOf(
            LanguageFinding("invented", Wording.ESTIMATE, PassageRef(0, 0)),
            LanguageFinding("começar", Wording.ASSERTION, PassageRef(0, 0))
        )))
        val valid = Evidence(0, 0, Relation.AGREES)
        for (claim in listOf(
            Claim(-1, listOf(valid)), Claim(0, listOf(valid, valid)), Claim(0, listOf(valid.copy(articleIndex = -1))),
            Claim(0, listOf(valid.copy(sentenceIndex = -1))), Claim(0, listOf(Evidence(0, null, Relation.UNCLEAR))),
            Claim(0, listOf(Evidence(0, null, Relation.NOT_FOUND)))
        )) assertTrue(story.copy(claims = listOf(claim)).perspectiveSummary().isEmpty())
        val unclear = Claim(0, listOf(Evidence(0, 0, Relation.UNCLEAR)))
        assertEquals("Uncertainty", story.copy(claims = listOf(unclear)).perspectiveSummary().single().title)
    }

    @Test fun repeatedFramesInOneReportAndRestrictedPassagesDoNotEstablishAPattern() {
        val frame = FrameFinding(Angle.LEGAL, PassageRef(0, 0))
        val story = Story(seed.copy(restricted = true), listOf(source, seed), perspectives = empty.copy(
            frames = listOf(frame, frame, frame.copy(ref = PassageRef(-1, 0)), frame.copy(ref = PassageRef(1, 80)))
        ))
        assertTrue(story.perspectiveSummary().isEmpty())
        val other = frame.copy(ref = PassageRef(1, 0))
        val summary = story.copy(perspectives = empty.copy(frames = listOf(frame, frame, other))).perspectiveSummary()
        assertEquals(listOf(frame.ref, other.ref), summary.single().references)
        assertTrue("2 reviewed reports" in summary.single().text)
    }

    @Test fun sparseFindingsMentionsAndUnmarkedNamesCannotEstablishAUniqueSpeaker() {
        val first = seed.copy(sentences = listOf("Ana disse que a obra começa amanhã."))
        val second = source.copy(sentences = listOf("José chegou.", "ANA chegou."))
        val speaker = VoiceFinding("Ana", VoiceMode.PARAPHRASE, PassageRef(-1, 0))
        val mention = VoiceFinding("José", VoiceMode.MENTION, PassageRef(0, 0))
        val partial = Story(first, listOf(second), perspectives = empty.copy(voices = listOf(speaker)))
        assertTrue(partial.perspectiveSummary().isEmpty())
        val both = partial.copy(perspectives = empty.copy(voices = listOf(speaker, mention)))
        assertTrue(both.perspectiveSummary().isEmpty())
        val distinct = both.copy(sources = listOf(second.copy(sentences = listOf("José chegou."))))
        assertTrue("paraphrases Ana" in distinct.perspectiveSummary().single().text)
        assertTrue(distinct.copy(perspectives = null).perspectiveSummary().isEmpty())
    }
}
