package dev.parallax.app

import java.time.Instant

/** The shared edition stays intact in the final copy. All dates and earlier reports are fictional. */
internal fun sampleVersions(story: Story): List<Story> {
    fun saved(day: Int) = Instant.parse("2025-06-${day}T16:00:00Z").toEpochMilli()
    val last = story.copy(
        seed = story.seed.copy(publishedAt = "2025-06-10"),
        sources = story.sources.zip(listOf("2025-06-11", "2025-06-12", "2025-06-09")) { source, date ->
            source.copy(publishedAt = date)
        },
        savedAt = saved(12), checkedAt = saved(12)
    )
    val (routes, cost, ridership) = last.seed.sentences
    val first = Story(
        seed = last.seed.copy(
            title = "City backs Saturday bus trial",
            sentences = listOf(routes, cost.replace("$2", "$1"), ridership.replace("20%", "10%"))
        ),
        demo = true, savedAt = saved(10)
    )
    val ledger = last.sources.first()
    val second = Story(
        seed = first.seed.copy(sentences = first.seed.sentences.take(2) + listOf(
            ridership, "Correction: Officials expect a 20% rise in ridership, not 10% as originally reported."
        )),
        sources = listOf(ledger.copy(
            title = "City votes for free Saturday rides",
            sentences = ledger.sentences.map { it.replace("$2", "$1") }
        )),
        claims = last.claims.map { Claim(it.sentenceIndex, listOf(Evidence(0, it.sentenceIndex, Relation.AGREES))) },
        perspectives = last.perspectives?.let { findings ->
            Perspectives(
                headlines = emptyList(),
                frames = findings.frames.filter { it.ref.articleIndex <= 0 && it.ref != PassageRef(0, 1) },
                voices = findings.voices.filter { it.ref.articleIndex <= 0 },
                language = findings.language.filter { it.ref.articleIndex == -1 }
            )
        },
        demo = true, savedAt = saved(11), checkedAt = saved(11)
    )
    return listOf(first, second, last)
}
