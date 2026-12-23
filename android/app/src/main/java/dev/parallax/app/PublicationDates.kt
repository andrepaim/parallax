package dev.parallax.app

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoField
import java.util.Locale

private val savedTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC)
private val compactOffset = Regex("""([+-]\d\d)(\d\d)$""")

internal fun formatSavedAt(time: Long?): String? = time?.let { savedTime.format(Instant.ofEpochMilli(it)) }

/**
 * Parse the entire publisher value. Truncating to a date first would accept invalid clocks,
 * appended prose and impossible dates. Never assume a time zone for a bare local date/time.
 */
internal fun Article.publicationLabel(savedAt: Long? = null): String? {
    val value = publishedAt.trim()
    if (value.length !in 10..40 || value[4] != '-' || value[0] !in '1'..'9') return null
    val observed = savedAt?.let(Instant::ofEpochMilli) ?: Instant.now()
    return try {
        if (value.length == 10) {
            LocalDate.parse(value).takeUnless { it > observed.atOffset(ZoneOffset.UTC).toLocalDate() }?.toString()
        } else {
            val timestamp = value.replace(' ', 'T').replace(compactOffset, "$1:$2")
            val parsed = DateTimeFormatter.ISO_DATE_TIME.parse(timestamp)
            if (parsed.isSupported(ChronoField.OFFSET_SECONDS)) {
                Instant.from(parsed).takeUnless { it > observed }?.let(savedTime::format)
            } else {
                val day = LocalDateTime.from(parsed).toLocalDate()
                day.takeUnless { it > observed.atOffset(ZoneOffset.UTC).toLocalDate() }?.toString()
            }
        }
    } catch (_: DateTimeException) {
        null
    }
}

internal fun Article.publicationDate(savedAt: Long? = null): String? = publicationLabel(savedAt)?.take(10)
