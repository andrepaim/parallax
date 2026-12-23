package dev.parallax.app.companion

import dev.parallax.app.Detail
import dev.parallax.app.EntityHint
import dev.parallax.app.Story

/** UTF-16 offsets into the original sentence, with an exclusive end, as used by Compose. */
data class Mention(val sentenceIndex: Int, val start: Int, val end: Int)
data class Entity(val name: String, val kind: String, val mentions: List<Mention>, val related: List<Detail>)

private val word = Regex("""[\p{L}\p{M}\p{N}_]+(?:[-’'][\p{L}\p{M}\p{N}_]+)*""")
private val connectors = setOf("of", "the", "da", "de", "do", "das", "dos", "e", "and")
private val ignore = setOf(
    "A", "An", "The", "This", "That", "It", "He", "She", "According", "In", "At", "From", "On", "To", "For",
    "And", "But", "As", "After", "Before", "By", "President", "Mayor", "Dr", "Mr", "Ms", "Mrs", "Starting",
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Saturdays", "Sunday", "January",
    "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    "O", "Os", "Um", "Uma", "Nos", "Nas", "Em", "Na", "No", "De", "Da", "Do", "Segundo", "Para",
    "Por", "Presidente", "Prefeito", "Ministro", "Dra", "Ele", "Ela", "Após", "Já", "Mas", "Com", "E"
)
private val organizations = setOf(
    "Agency", "Transit", "Ministry", "Bank", "Council", "University", "Association", "Foundation", "Institute",
    "Department", "Court", "House", "Group", "Union", "Nations", "Company", "Inc", "Corp", "Labs",
    "Banco", "Agência", "Universidade", "Instituto", "Ministério", "Tribunal", "Conselho", "Câmara",
    "Pagamentos", "Fundação", "Associação", "Grupo", "União", "Organização", "Secretaria", "Prefeitura", "Governo"
)
private val placeMarkers = setOf("in", "em", "na", "no", "near", "from", "para")
private val places = setOf(
    "São Paulo", "Rio de Janeiro", "Brasília", "Brasil", "Brazil", "Portugal", "Lisboa", "Lisbon",
    "Estados Unidos", "United States", "New York", "London", "Londres", "Paris", "China"
)
private val concepts = setOf(
    "pilot", "ridership", "inflation", "interest rate", "interest rates", "climate change",
    "artificial intelligence", "public transit", "gross domestic product", "carbon emissions",
    "pix", "projeto piloto", "inflação", "taxa de juros", "mudança climática", "mudanças climáticas",
    "inteligência artificial", "transporte público", "produto interno bruto", "emissões de carbono"
)

private data class Sentence(val article: Int, val index: Int, val text: String) {
    val words = word.findAll(text).map { match ->
        val value = match.value.removeSuffix("'s").removeSuffix("’s")
        Word(value, match.range.first, match.range.first + value.length)
    }.toList()
}

private data class Word(val text: String, val start: Int, val end: Int) {
    val capitalized get() = text.first().isUpperCase() && text !in ignore
}

private fun Sentence.names(): List<EntityHint> = buildList {
    var i = 0
    while (i < words.size) {
        val first = words[i]
        val previous = words.getOrNull(i - 1)?.text?.lowercase()
        i++
        if (!first.capitalized || first.text.lowercase() in concepts) continue
        val capitals = mutableListOf(first.text)
        var end = first.end
        while (i < words.size && capitals.size < 8 && words[i].start == end + 1 && text[end] == ' ') {
            val connector = words[i].text
            val next = if (connector in connectors && connector != "and" && connector != "e") i + 1 else i
            val part = words.getOrNull(next) ?: break
            if (part.text.length == 1 || part.text.lowercase() in concepts || !part.capitalized || (next != i && part.start != words[i].end + 1)) break
            capitals.add(part.text)
            end = part.end
            i = next + 1
        }
        val name = text.substring(first.start, end)
        val kind = when {
            name.length !in 2..100 || name.lowercase() in concepts -> continue
            name in places -> "Place"
            capitals.any { it in organizations } || name.all(Char::isUpperCase) ||
                (first.text.all(Char::isLetter) && first.text.drop(1).any(Char::isUpperCase)) -> "Organization"
            previous in placeMarkers -> "Place"
            capitals.size >= 2 -> "Person"
            else -> continue
        }
        add(EntityHint(name, emptyList(), kind))
    }
}

private fun EntityHint.forms(): List<String> = buildList {
    add(name)
    addAll(aliases.take(12).filter { it.length in 2..100 && it !in ignore && it.lowercase() !in connectors })
    val parts = name.split(' ').filterNot { it in connectors }
    if (parts.size >= 2) {
        if (kind == "Person" && parts.last().length >= 2) add(parts.last())
        if (kind == "Organization" || kind == "Concept") {
            add(parts.mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString(""))
        }
    }
}.distinct()

/** Model annotations can refine local labels, but all offsets and source links come from saved text. */
fun entityIndex(story: Story): List<Entity> {
    val sentences = buildList {
        story.seed.sentences.forEachIndexed { i, text -> add(Sentence(-1, i, text)) }
        story.sources.forEachIndexed { article, source ->
            source.sentences.forEachIndexed { i, text -> add(Sentence(article, i, text)) }
        }
    }
    // Include names from other reporting so a second person with the same surname blocks the alias.
    val candidates = linkedMapOf<String, EntityHint>()
    sentences.forEach { sentence -> sentence.names().forEach { candidates.putIfAbsent(it.name, it) } }
    val body = story.seed.sentences.joinToString("\n").lowercase()
    concepts.filter { it in body }.forEach { candidates[it] = EntityHint(it, emptyList(), "Concept") }
    val hints = story.entities.orEmpty().take(64).filter { hint ->
        hint.name.length in 2..100 && hint.kind in setOf("Person", "Organization", "Place", "Concept") &&
            story.seed.sentences.any { hint.name in it }
    }
    hints.forEach { candidates[it.name] = it }
    val forms = candidates.values.associateWith { it.forms() }
    val aliases = forms.values.flatMap { it.drop(1) }.toSet()
    // An acronym standing alone is a weak guess. Prefer an expansion, or skip the ambiguous span.
    val owners = mutableMapOf<String, MutableSet<EntityHint>>()
    for ((candidate, labels) in forms) {
        if (candidate.name in aliases && candidate !in hints && candidate.name.all(Char::isUpperCase)) continue
        for (label in labels) owners.getOrPut(label) { mutableSetOf() }.add(candidate)
    }
    val byFirst = owners.keys.sortedByDescending { it.length }.groupBy { word.find(it)?.value?.lowercase() }
    val mentions = linkedMapOf<EntityHint, MutableList<Mention>>()
    val canonical = mutableSetOf<EntityHint>()
    val related = mutableMapOf<EntityHint, MutableSet<Detail>>()
    for (sentence in sentences) {
        var covered = 0
        for (token in sentence.words) {
            if (token.start < covered) continue
            val labels = byFirst[token.text.lowercase()] ?: continue
            val match = labels.firstOrNull { label ->
                val end = token.start + label.length
                sentence.text.regionMatches(token.start, label, 0, label.length, ignoreCase = label in concepts) &&
                    sentence.words.binarySearchBy(end) { it.end } >= 0
            } ?: continue
            covered = token.start + match.length
            val entity = owners.getValue(match).singleOrNull() ?: continue
            if (sentence.article < 0) {
                if (entity.name == match) canonical.add(entity)
                mentions.getOrPut(entity) { mutableListOf() }.add(Mention(sentence.index, token.start, covered))
            } else {
                related.getOrPut(entity) { linkedSetOf() }.add(Detail(sentence.article, sentence.index))
            }
        }
    }
    return mentions.mapNotNull { (hint, ranges) ->
        if (hint in canonical) Entity(hint.name, hint.kind, ranges, related[hint].orEmpty().toList()) else null
    }
}
