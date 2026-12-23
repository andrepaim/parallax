package dev.parallax.app

import dev.parallax.app.discovery.ArticleText
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class EvolutionTest {
    private val observed = Instant.parse("2025-03-09T12:30:00Z").toEpochMilli()
    private val article = Article("https://news.example/a", "Route", "News", "2025-03-08", listOf("Bus fares will fall."))
    private val source = Article("https://press.example/b", "Tarifas", "Jornal", "", listOf("As tarifas não vão cair."))

    @Test fun publicationOrderIsIndependentOfFirstObservationOrCheckDate() {
        val late = article.copy(publishedAt = "2025-03-08T11:00:00-0300")
        val earlier = source.copy(publishedAt = "2025-03-08T14:30:00+02:00")
        val unknown = article.copy(url = "https://news.example/c", publishedAt = "")
        val old = Story(late, listOf(unknown))
        val fresh = Story(late, listOf(earlier, unknown), savedAt = observed, checkedAt = observed + 1000)
        val timeline = evolution(listOf(old, fresh)).timeline
        assertEquals(listOf(earlier, late, unknown), timeline.map { it.evidence.article })
        assertEquals(listOf("2025-03-08 12:30 UTC", "2025-03-08 14:00 UTC", null), timeline.map { it.published })
        assertEquals(listOf(observed, null, null), timeline.map { it.firstSeen })
        assertSame(old, timeline.last().evidence.story)
        assertEquals("2025-03-09 12:30 UTC", formatSavedAt(observed))
        assertNull(formatSavedAt(null))
    }

    @Test fun invalidIncompleteOrFuturePublicationValuesDoNotSupplyDates() {
        for (value in listOf("", "2025-02-29", "2025-03-08 revised", "31/01/2025",
            "2025-03-08T25:61:00", "2025-03-08T11:00+21:00", "2025-03-10", "2025-03-09T10:00:00-03:00")) {
            assertNull(value, article.copy(publishedAt = value).publicationDate(observed))
        }
        assertEquals("2024-02-29", article.copy(publishedAt = "2024-02-29 08:00:00").publicationLabel(observed))
        assertEquals("2025-03-08", article.copy(publishedAt = "2025-03-09T01:15:00+03:00").publicationDate(observed))
    }

    @Test fun laterMetadataMustBeConsistentWithTheEarliestObservation() {
        val old = Story(article.copy(publishedAt = ""), savedAt = observed)
        val fresh = Story(article, savedAt = observed + 86_400_000)
        val dated = evolution(listOf(old, fresh)).timeline.single()
        assertEquals("2025-03-08", dated.published)
        assertEquals(old.savedAt, dated.firstSeen)
        assertSame(fresh, dated.evidence.story)
        val future = fresh.copy(seed = article.copy(publishedAt = "2025-03-10"))
        assertNull(evolution(listOf(old, future)).timeline.single().published)
    }

    @Test fun reorderAndFailedChecksCannotProveRemovalsOrCreateNewReports() {
        val other = source.copy(url = "https://press.example/c", sentences = listOf("Outra edição."))
        val old = Story(article, listOf(source, other))
        val missing = Story(article, listOf(other, source.copy(restricted = true)))
        val unreadable = Story(article, listOf(source.copy(sentences = emptyList())))
        val reordered = Story(article, listOf(other, source))
        val copies = listOf(old, missing, unreadable, reordered)
        assertTrue(evolution(copies).developments.isEmpty())
        assertTrue(evolution(copies).revisions.isEmpty())
        val edited = source.copy(title = "Nova tarifa", sentences = listOf("A tarifa vai subir."))
        val result = evolution(copies.dropLast(1) + Story(article, listOf(other, edited)))
        val diff = result.revisions.single()
        assertSame(old, diff.before.story)
        assertEquals(PassageRef(0, -1), diff.before.ref)
        assertEquals(PassageRef(1, -1), diff.after.ref)
        assertEquals("Nova tarifa", diff.after.text)
        assertEquals(source.sentences.single(), diff.removed.single().text)
        assertEquals(edited.sentences.single(), diff.added.single().text)
        assertFalse(result.changes.any { it.kind == ChangeKind.REPORT })
    }

    @Test fun revisionsPreserveExactOccurrencesAndDoNotTurnMovesIntoEdits() {
        val old = Story(article.copy(sentences = listOf("A.", "B.", "A.", "C.")))
        val moved = Story(article.copy(sentences = listOf("C.", "A.", "B.", "A.")))
        val fresh = Story(article.copy(sentences = listOf("A.", "B.", "C.")))
        val result = evolution(listOf(old, moved, fresh))
        val removed = result.revisions.single().removed.single()
        assertSame(moved, removed.story)
        assertEquals(PassageRef(-1, 3), removed.ref)
        assertEquals("A.", removed.text)
        assertEquals(ChangeKind.REMOVED, result.changes.single().kind)
    }

    @Test fun publisherFixturesRequireExplicitNoticesAndUnambiguousFigureContext() {
        fun report(figure: String, notice: String) = ArticleText.extract("https://jornal.example/escola", """
            <meta property="article:published_time" content="2025-03-07T09:00:00-03:00">
            <article><h1>Educação no estado</h1>
              <p>O investimento será de R$ $figure milhões.</p>
              <p>$notice</p>
              <p>A secretaria informou que as novas escolas vão oferecer vagas para estudantes de toda a região.</p>
              <p>Os moradores de cinco municípios terão acesso a aulas de manhã e de tarde durante o ano letivo.</p>
            </article>
        """.trimIndent())
        val old = Story(report("2,5", "O projeto inicia em março."))
        val fresh = Story(report("3,7", "Correção: O investimento inicial foi informado incorretamente."))
        val changes = evolution(listOf(old, fresh)).changes
        assertEquals(listOf("O investimento será de R$ 2,5 milhões.", "O investimento será de R$ 3,7 milhões."),
            changes.single { it.kind == ChangeKind.FIGURE }.evidence.map { it.text })
        assertTrue(changes.single { it.kind == ChangeKind.CORRECTION }.evidence.single().text.startsWith("Correção:"))
        val unrelated = Story(old.seed.copy(sentences = listOf("Foram abertas 30 vagas.",
            "A diretora pediu a correção da prova.", "A spokesperson requested a correction.", "Update: Work continues.")))
        assertTrue(evolution(listOf(old, unrelated)).changes.all { it.kind == ChangeKind.PASSAGE })
        val many = Story(article.copy(sentences = listOf("Work costs $1 million.", "Work costs $2 million.")))
        val one = Story(article.copy(sentences = listOf("Work costs $3 million.")))
        assertFalse(evolution(listOf(many, one)).changes.any { it.kind == ChangeKind.FIGURE })
    }

    @Test fun disagreementAndPerspectiveKeepIndependentEvidenceAndIgnoreStaleReferences() {
        val before = Story(article)
        val ref = PassageRef(0, 0)
        val quote = source.copy(sentences = listOf("Ana disse que as tarifas vão subir."))
        val valid = Evidence(0, 0, Relation.DISAGREES)
        val story = Story(article, listOf(quote), listOf(Claim(0, listOf(valid))),
            additions = listOf(Detail(0, 0)),
            perspectives = Perspectives(emptyList(), listOf(FrameFinding(Angle.ECONOMIC, ref)),
                listOf(VoiceFinding("Ana", VoiceMode.PARAPHRASE, ref)), emptyList()))
        val result = evolution(listOf(before, story))
        val counter = result.changes.single { it.kind == ChangeKind.DISAGREEMENT }
        assertEquals(listOf(article, quote), counter.evidence.map { it.article })
        assertTrue(counter.evidence.all { it.story === story })
        assertEquals(setOf("Economic framing", "Paraphrase · Ana"),
            result.changes.filter { it.kind == ChangeKind.PERSPECTIVE }.map { it.explanation }.toSet())
        assertTrue(result.changes.any { it.kind == ChangeKind.PASSAGE })
        assertTrue(evolution(listOf(before, story, story.copy(savedAt = observed))).changes.isEmpty())
        for (items in listOf(listOf(valid, valid), listOf(valid.copy(sentenceIndex = 5)),
            listOf(valid.copy(articleIndex = -1)), listOf(valid.copy(relation = Relation.QUALIFIES)))) {
            val invalid = story.copy(claims = listOf(Claim(0, items)))
            assertFalse(evolution(listOf(before, invalid)).changes.any { it.kind == ChangeKind.DISAGREEMENT })
        }
    }

    @Test fun aChangedFigureDoesNotEstablishANewAngleOrCorrection() {
        val frame = FrameFinding(Angle.ECONOMIC, PassageRef(-1, 0))
        fun story(amount: Int) = Story(article.copy(title = "City spends $amount million euros",
            sentences = listOf("The city spent $amount million euros.")),
            perspectives = Perspectives(emptyList(), listOf(frame), emptyList(), emptyList()))
        val changes = evolution(listOf(story(1), story(2))).changes
        assertEquals(setOf(ChangeKind.HEADLINE, ChangeKind.FIGURE), changes.map { it.kind }.toSet())
        assertEquals(listOf(-1, 0), changes.filter { it.kind == ChangeKind.FIGURE }.map { it.evidence.last().ref.sentenceIndex })
    }

    @Test fun changesStayBoundedWithoutTruncatingTheSavedEdits() {
        fun large(version: Int, report: Int) = article.copy(url = "https://news.example/$report",
            sentences = List(160) { "Version $version, sentence $it of this report." })
        val copies = List(9) { v -> Story(large(v, 0), List(8) { large(v, it + 1) }) }
        val result = evolution(copies)
        assertEquals(5 * 9, result.revisions.size)
        assertTrue(result.revisions.all { it.removed.size == 160 && it.added.size == 160 })
        assertTrue(result.changes.size <= 12 && result.developments.size <= 60)
        assertEquals(159, result.revisions.last().added.last().ref.sentenceIndex)
    }

    @Test fun exampleKeepsOriginalEditionAndShowsEarlierObservations() {
        val original = edition(File("src/main/assets/edition.json").readText())
        val copies = sampleVersions(original)
        val sample = copies.last()
        assertEquals(original.claims, sample.claims)
        assertEquals(original.perspectives, sample.perspectives)
        assertEquals(original.seed.sentences, sample.seed.sentences)
        assertEquals(original.sources.map { it.sentences }, sample.sources.map { it.sentences })
        val result = evolution(copies)
        assertEquals("Council resolution", result.timeline.first().evidence.article.publisher)
        assertEquals(sample.savedAt, result.timeline.first().firstSeen)
        assertTrue(result.developments.any { it.kind == ChangeKind.CORRECTION })
        assertTrue(result.changes.none { it.kind == ChangeKind.CORRECTION })
        assertTrue(result.changes.map { it.kind }.containsAll(listOf(ChangeKind.REPORT, ChangeKind.HEADLINE,
            ChangeKind.FIGURE, ChangeKind.PASSAGE, ChangeKind.DISAGREEMENT, ChangeKind.PERSPECTIVE)))
    }
}
