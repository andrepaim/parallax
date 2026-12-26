package dev.parallax.desk

import dev.parallax.app.Article
import dev.parallax.app.publicationLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

private val ago = Regex("""(?:há\s+|hace\s+)?(\d{1,3})\s+(min|hour|hora|day|dia|día|week|semana)\p{L}*(?:\s+(?:ago|atrás))?""", RegexOption.IGNORE_CASE)
private val written = listOf("MMM d, uuuu", "MMMM d, uuuu", "d MMM uuuu", "d MMMM uuuu").map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT) } +
    listOf("d 'de' MMM'.' 'de' uuuu", "d 'de' MMMM 'de' uuuu").map { DateTimeFormatter.ofPattern(it, Locale.forLanguageTag("pt-BR")).withResolverStyle(ResolverStyle.STRICT) }

/** A complete date or nothing. Search services write some dates as "há 4 dias", which is precise enough for a day. */
fun readDate(raw: String, now: Long): String {
    val value = raw.trim()
    Article("https://example.com/a", "", "", value, emptyList()).publicationLabel(now)?.let { return if (value.length == 10) value else it.isoTime() }
    ago.matchEntire(value)?.let {
        val amount = it.groupValues[1].toLong()
        val seconds = when (it.groupValues[2].lowercase()) { "min" -> 60L; "hour", "hora" -> 3600L; "day", "dia", "día" -> 86400L; else -> 604800L }
        return Instant.ofEpochMilli(now).minusSeconds(amount * seconds).atOffset(ZoneOffset.UTC).toLocalDate().toString()
    }
    for (format in written) try {
        val date = LocalDate.parse(value, format)
        if (date <= Instant.ofEpochMilli(now).atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1)) return date.toString()
    } catch (_: DateTimeParseException) { }
    return ""
}
private fun String.isoTime() = if (length == 10) this else take(10) + "T" + substring(11, 16) + "Z"

private val eventDate = Regex("""\d{4}(-\d{2}(-\d{2})?)?""")
/** "2026", "2026-12" or "2026-12-16". */
fun validEventDate(value: String?): String? = value?.trim()?.takeIf { text ->
    eventDate.matches(text) && runCatching { LocalDate.parse(text + "-01-01".substring(text.length - 4)) }.isSuccess && text.take(4).toInt() in 1000..2200
}
