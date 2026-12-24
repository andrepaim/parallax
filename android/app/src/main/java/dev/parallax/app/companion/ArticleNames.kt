package dev.parallax.app.companion

import dev.parallax.app.EntityHint
import java.text.Normalizer
import java.util.Locale

private val space = Regex("""[\s\p{Z}]+""")
private val chunk = Regex("""[^\s\p{Z}]+""")
private val word = Regex("""(?:\p{Lu}\.){2,}|\p{Lu}\.(?=[\s\p{Z}]+\p{Lu})|[\p{L}\p{M}\p{N}_]+(?:[-’'][\p{L}\p{M}\p{N}_]+)*+""")

// Normalize only lookup keys. All highlight offsets refer to the original article.
internal fun nameKey(label: String): String =
    Normalizer.normalize(label.replace('’', '\'').replace(space, " "), Normalizer.Form.NFC)

internal data class ArticleWord(val text: String, val start: Int, val end: Int)

internal fun articleWords(text: String): List<ArticleWord> = buildList {
    val skipped = chunk.findAll(text).filter {
        '@' in it.value || "://" in it.value || it.value.contains("www.", ignoreCase = true)
    }.map { it.range }.iterator()
    var skip = if (skipped.hasNext()) skipped.next() else null
    for (match in word.findAll(text)) {
        val start = match.range.first
        while (skip != null && start > skip.last) skip = if (skipped.hasNext()) skipped.next() else null
        if (skip != null && start in skip) continue
        val value = match.value.removeSuffix("'s").removeSuffix("’s")
        add(ArticleWord(nameKey(value), start, start + value.length))
    }
}

internal val connectors = setOf("of", "the", "da", "de", "do", "das", "dos", "e", "and", "van", "von", "del", "la")
private val officers = setOf("CEO", "CFO", "COO", "CTO", "CMO", "CIO")
private val royalTitles = setOf("King", "Queen", "Prince", "Princess")
private val titles = officers + setOf(
    "President", "Vice", "Vice-President", "Mayor", "Dr", "Mr", "Ms", "Mrs", "Prime", "Minister", "Governor",
    "Senator", "Director", "Professor", "Judge", "Chief", "Executive", "Officer", "Chairman", "Secretary",
    "Presidente", "Vice-presidente", "Prefeito", "Prefeita", "Ministro", "Ministra", "Dra", "Senador",
    "Senadora", "Governador", "Governadora", "Deputado", "Deputada", "Diretor", "Diretora", "Repórter"
)
private val ignore = titles + setOf(
    "A", "An", "The", "This", "That", "It", "He", "She", "According", "In", "At", "From", "On", "To", "For",
    "And", "But", "As", "After", "Before", "By", "Starting", "With", "When", "His", "Her", "They", "We",
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Saturdays", "Sunday", "January",
    "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    "O", "Os", "Um", "Uma", "Nos", "Nas", "Em", "Na", "No", "De", "Da", "Do", "Segundo", "Para",
    "Por", "Ele", "Ela", "Após", "Já", "Mas", "Com", "E", "Ao", "À", "Nesta", "Neste", "Que", "Como",
    "S.A.", "D.C.", "NEWS", "MORE", "HERE", "MAIS", "TAMBÉM",
    "Breaking", "Read", "Watch", "Leia", "Veja", "Confira", "Saiba", "Assista",
    "BREAKING", "READ", "WATCH", "LEIA", "VEJA", "CONFIRA", "SAIBA", "ASSISTA"
)
private val organizations = setOf(
    "Agency", "Transit", "Ministry", "Bank", "Council", "University", "Association", "Foundation", "Institute",
    "Department", "Court", "House", "Group", "Union", "Nations", "Company", "Inc", "Corp", "Labs", "Organization",
    "Committee", "Party", "Commission", "Authority", "Office", "Technologies", "Holdings", "Corporation",
    "Banco", "Agência", "Universidade", "Instituto", "Ministério", "Tribunal", "Conselho", "Câmara",
    "Pagamentos", "Fundação", "Associação", "Grupo", "União", "Organização", "Secretaria", "Prefeitura", "Governo",
    "Partido", "Comissão", "Federação", "Companhia", "Polícia", "Comitê", "Congresso", "Senado"
)
private val media = setOf("Times", "Post", "Journal", "News", "Tribune", "Press", "Herald", "Jornal", "Folha", "Gazeta")
private val landmarks = setOf("Palace", "Palácio", "Mountain", "River", "Airport", "Aeroporto", "Praça", "Avenida")
private val placeMarkers = setOf("in", "em", "na", "no", "near", "from", "visited", "visitou")
private val places by lazy {
    val portuguese = Locale.forLanguageTag("pt-BR")
    buildSet {
        for (code in Locale.getISOCountries()) {
            val country = Locale.Builder().setRegion(code).build()
            add(country.getDisplayCountry(Locale.ENGLISH))
            add(country.getDisplayCountry(portuguese))
        }
        addAll(listOf(
            "Acre", "Alagoas", "Amapá", "Amazonas", "Bahia", "Ceará", "Distrito Federal", "Espírito Santo",
            "Goiás", "Maranhão", "Mato Grosso", "Mato Grosso do Sul", "Minas Gerais", "Pará", "Paraíba", "Paraná",
            "Pernambuco", "Piauí", "Rio de Janeiro", "Rio Grande do Norte", "Rio Grande do Sul", "Rondônia",
            "Roraima", "Santa Catarina", "São Paulo", "Sergipe", "Tocantins"
        ))
        addAll(listOf("Brasília", "Lisboa", "Lisbon", "New York", "New York City",
            "London", "Londres", "Paris", "San Francisco", "Washington", "US", "USA", "UK", "EUA", "U.S.", "U.K."))
    }
}
internal val concepts = setOf(
    "pilot", "ridership", "inflation", "interest rate", "interest rates", "climate change",
    "artificial intelligence", "public transit", "gross domestic product", "carbon emissions",
    "pix", "projeto piloto", "inflação", "taxa de juros", "mudança climática", "mudanças climáticas",
    "inteligência artificial", "transporte público", "produto interno bruto", "emissões de carbono"
)

internal fun usableAlias(value: String) =
    value.length in 2..100 && value !in ignore && value.lowercase() !in connectors

private fun String.acronym() = length in 2..10 && all { it.isUpperCase() || it == '.' }
private fun String.namePart() = first().isUpperCase() && length in 2..100 && this !in ignore && lowercase() !in concepts

private val technicalTerms = setOf("AI", "IA")
private val conjunctions = setOf("and", "e")
private val determiners = setOf("a", "o", "da", "do")
private val copulas = setOf("is", "was", "will", "became", "é", "era", "será", "vai", "se")
private val companyNouns = setOf("company", "firm", "agency", "startup", "empresa", "companhia", "agência", "estatal")
private val companyVerbs = setOf("invested", "acquired", "launched", "reported", "issued", "investiu", "adquiriu", "lançou", "autorizou")

// Limit the predicate to a short noun phrase. A company director is a person.
private val companyDescription = Regex(
    """^(?:(?:is|was|will (?:now )?be|is going to be|became|will become) (?:a|an) """ +
        """(?:(?!(?:at|of|in|for|from|with|to) )[\p{L}-]+ ){0,4}(?:company|firm|startup|corporation)""" +
        """|(?:é|era|será|vai ser|se tornou|vai se tornar) uma (?:empresa|companhia|startup))""" +
        """(?=$|[.,:;!?—–)]| (?:[—–-]|(?:and|that|based|headquartered|de|que)\b))""",
    RegexOption.IGNORE_CASE
)

internal class ArticleSentence(val article: Int, val index: Int, val text: String) {
    val words = articleWords(text)

    private fun adjacent(i: Int): Boolean {
        if (i !in 1 until words.size) return false
        val gap = text.substring(words[i - 1].end, words[i].start)
        return gap.isNotEmpty() && gap.all(Char::isWhitespace)
    }

    private fun companyContext(start: Int, end: Int): Boolean {
        val before = words.getOrNull(start - 1)?.text?.lowercase()
        val after = words.getOrNull(end)?.text
        if (adjacent(start) && before in companyNouns) return true
        if (adjacent(end) && (after in officers || after in companyVerbs)) return true
        if (adjacent(end) && after in copulas) {
            val offset = words[end].start
            val phrase = nameKey(text.substring(offset, minOf(offset + 100, text.length)))
            if (companyDescription.containsMatchIn(phrase)) return true
        }
        // A coordinated subject shares the verb, e.g. "Apple and Microsoft invested".
        return after in conjunctions && words.getOrNull(end + 2)?.text in companyVerbs &&
            adjacent(end) && adjacent(end + 1) && adjacent(end + 2)
    }

    private fun shortForm(start: Int, end: Int): String? {
        val short = words.getOrNull(end) ?: return null
        if (end - start < 2 || !short.text.acronym() || text.getOrNull(short.end) != ')' ||
            text.substring(words[end - 1].end, short.start).trim() != "(") return null
        val parts = words.subList(start, end)
        val all = parts.map { it.text.first().uppercaseChar() }.joinToString("")
        val main = parts.filterNot { it.text in connectors }.map { it.text.first() }.joinToString("")
        // "U.S. Department of Justice (DOJ)" also permits omitting a country prefix.
        return short.text.takeIf { it == main || it == all || (parts.first().text in places && it == all.drop(1)) }
    }

    /** Do not join adjacent names across the boundaries supplied by a comparison. */
    fun names(annotated: Set<Int>, repeated: Set<String>): List<EntityHint> = buildList {
        var i = 0
        while (i < words.size) {
            val start = i++
            val first = words[start]
            if (start in annotated || !first.text.namePart()) continue
            if (first.text in royalTitles && adjacent(i) && words[i].text.namePart()) continue
            val capitals = mutableListOf(first.text)
            while (capitals.size < 8 && adjacent(i)) {
                var next = i
                while (adjacent(next) && words[next].text in connectors && words[next].text !in conjunctions) next++
                if (!adjacent(next) || next in annotated || !words[next].text.namePart()) break
                capitals.add(words[next].text)
                i = next + 1
            }
            val last = words[i - 1]
            val name = text.substring(first.start, last.end)
            val key = nameKey(name)
            val previous = words.getOrNull(start - 1)?.text?.lowercase()
            val short = shortForm(start, i)
            val kind = when {
                name.length !in 2..100 || key.lowercase() in concepts -> continue
                key in technicalTerms -> "Concept"
                key in places -> "Place"
                short != null || capitals.any { it in organizations } -> "Organization"
                capitals.size > 1 && capitals.any { it in media } -> "Organization"
                capitals.size > 1 && capitals.any { it in landmarks } -> "Place"
                capitals.size == 2 && first.text.acronym() && capitals.last() in places -> "Organization"
                capitals.size > 1 && capitals.all { it.acronym() } -> continue
                key.acronym() || (capitals.size == 1 && companyContext(start, i)) -> "Organization"
                previous in placeMarkers && adjacent(start) -> "Place"
                capitals.size > 1 -> "Person"
                key.endsWith('.') -> continue
                key.all(Char::isLetter) && key.drop(1).any(Char::isUpperCase) -> "Organization"
                key in repeated && previous in determiners && adjacent(start) -> "Organization"
                else -> continue
            }
            add(EntityHint(name, listOfNotNull(short), kind))
        }
    }
}
