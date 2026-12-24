package dev.parallax.app.companion

import dev.parallax.app.Detail
import dev.parallax.app.EntityHint
import dev.parallax.app.Story

/** UTF-16 offsets into the original sentence, with an exclusive end, as used by Compose. */
data class Mention(val sentenceIndex: Int, val start: Int, val end: Int)
data class Entity(val name: String, val kind: String, val mentions: List<Mention>, val related: List<Detail>)

private val suffixes = setOf("Jr", "Sr", "Júnior", "Filho", "Neto", "II", "III", "IV")

private fun EntityHint.forms(): List<String> = buildList {
    add(nameKey(name))
    addAll(aliases.take(12).filter(::usableAlias).map(::nameKey))
    val parts = articleWords(name).map { it.text }.filterNot { it in connectors }
    if (parts.size >= 2) {
        if (kind == "Person") {
            val surname = parts.drop(1).lastOrNull { it !in suffixes }
            if (surname != null && usableAlias(surname) && !surname.endsWith('.')) add(surname)
        }
        if (kind == "Organization" || kind == "Concept") {
            val initials = parts.map { it.first().uppercaseChar() }.joinToString("")
            if (usableAlias(initials)) add(initials)
        }
    }
}.distinct()

private class Label(val key: String) {
    private val words = articleWords(key)
    val first = words.firstOrNull()?.text?.lowercase()
    val size = words.size

    fun matches(sentence: ArticleSentence, index: Int): Boolean {
        val start = sentence.words[index].start
        val end = sentence.words.getOrNull(index + size - 1)?.end ?: return false
        if (end - start > 100) return false
        return nameKey(sentence.text.substring(start, end)).equals(key, ignoreCase = key in concepts)
    }
}

private fun List<ArticleSentence>.candidates(story: Story): Map<String, EntityHint> {
    val hints = story.entities.orEmpty().take(64).filter { hint ->
        hint.name.length in 2..100 && hint.kind in setOf("Person", "Organization", "Place", "Concept") &&
            story.seed.sentences.any { hint.name in it }
    }.associateBy { nameKey(it.name) }
    val labels = hints.keys.map(::Label).groupBy { it.first }
    val repeated = flatMap { it.words }.groupingBy { it.text }.eachCount().filterValues { it > 1 }.keys
    val candidates = linkedMapOf<String, EntityHint>()
    // A second full name in other reporting can disambiguate (or rule out) a surname.
    for (sentence in this) {
        val annotated = mutableSetOf<Int>()
        for ((index, word) in sentence.words.withIndex()) {
            for (label in labels[word.text.lowercase()].orEmpty()) {
                if (label.matches(sentence, index)) annotated.addAll(index until index + label.size)
            }
        }
        for (candidate in sentence.names(annotated, repeated)) {
            val key = nameKey(candidate.name)
            val prior = candidates[key]
            // A direct description ("is a software company") outweighs a preposition ("from Acme").
            if (prior == null || (prior.kind == "Place" && candidate.kind == "Organization")) candidates[key] = candidate
            else if (candidate.aliases.isNotEmpty()) candidates[key] = prior.copy(aliases = (prior.aliases + candidate.aliases).distinct())
        }
    }
    val body = nameKey(story.seed.sentences.joinToString("\n")).lowercase()
    for (concept in concepts.filter { it in body }) candidates[concept] = EntityHint(concept, emptyList(), "Concept")
    val aliases = (candidates.values + hints.values).flatMap { it.forms().drop(1) }.toSet()
    // A short form by itself is weaker evidence than its expansion. Preserve competing
    // owners so a shared surname or acronym never becomes an independent link.
    candidates.keys.removeAll(aliases)
    candidates.putAll(hints)
    return candidates
}

/** Model annotations can refine local labels, but all offsets and source links come from saved text. */
fun entityIndex(story: Story): List<Entity> {
    if (story.seed.restricted) return emptyList()
    val sentences = buildList {
        story.seed.sentences.forEachIndexed { i, text -> add(ArticleSentence(-1, i, text)) }
        story.sources.forEachIndexed { article, source ->
            if (!source.restricted) source.sentences.forEachIndexed { i, text -> add(ArticleSentence(article, i, text)) }
        }
    }
    val owners = mutableMapOf<String, MutableSet<EntityHint>>()
    for (candidate in sentences.candidates(story).values) {
        for (label in candidate.forms()) owners.getOrPut(label) { mutableSetOf() }.add(candidate)
    }
    val byFirst = owners.keys.sortedByDescending { it.length }.map(::Label).groupBy { it.first }
    val mentions = linkedMapOf<EntityHint, MutableList<Mention>>()
    val canonical = mutableMapOf<EntityHint, String>()
    val related = mutableMapOf<EntityHint, MutableSet<Detail>>()
    for (sentence in sentences) {
        var covered = 0
        for ((index, token) in sentence.words.withIndex()) {
            if (index < covered) continue
            val labels = byFirst[token.text.lowercase()] ?: continue
            val match = labels.firstOrNull { it.matches(sentence, index) } ?: continue
            covered = index + match.size
            val entity = owners.getValue(match.key).singleOrNull() ?: continue
            if (sentence.article < 0) {
                val end = sentence.words[covered - 1].end
                if (nameKey(entity.name) == match.key) {
                    val surface = sentence.text.substring(token.start, end)
                    canonical.putIfAbsent(entity, if (surface.equals(entity.name, ignoreCase = true)) entity.name else surface)
                }
                mentions.getOrPut(entity) { mutableListOf() }.add(Mention(sentence.index, token.start, end))
            } else {
                related.getOrPut(entity) { linkedSetOf() }.add(Detail(sentence.article, sentence.index))
            }
        }
    }
    return mentions.mapNotNull { (hint, ranges) ->
        canonical[hint]?.let { Entity(it, hint.kind, ranges, related[hint].orEmpty().toList()) }
    }
}
