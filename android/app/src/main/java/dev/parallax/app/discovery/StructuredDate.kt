package dev.parallax.app.discovery

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import java.time.DateTimeException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

private fun JsonElement?.stringValue(): String? =
    this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()

private fun JsonElement.entries(): List<JsonObject> = when {
    isJsonArray -> asJsonArray.filter { it.isJsonObject }.map { it.asJsonObject }
    isJsonObject -> listOf(asJsonObject)
    else -> emptyList()
}

private fun identity(url: String): String? = url.toHttpUrlOrNull()?.newBuilder()
    ?.fragment(null)?.build()?.toString()?.trimEnd('/')

/** Only a top-level article describing the current page can supply its publication date.
 * Ignore nested recommendations, comments, modification times and contradictory metadata. */
internal fun structuredDate(document: Document, url: String, title: String): String {
    val page = identity(url) ?: return ""
    val dates = mutableSetOf<LocalDate>()
    val timestamps = mutableSetOf<OffsetDateTime>()
    val localDays = mutableSetOf<LocalDate>()
    val blocks = document.select("script[type=application/ld+json]")
    if (blocks.size > 16) return ""
    for (script in blocks) {
        val raw = script.data()
        if (raw.length > 65536 || "datePublished" !in raw) continue
        val root = try { JsonParser.parseString(raw) } catch (_: RuntimeException) { continue }
        val nodes = root.entries()
        for (item in nodes + nodes.flatMap { it.get("@graph")?.entries().orEmpty() }) {
            if (item.get("@type").stringValue() !in setOf("Article", "NewsArticle", "ReportageNewsArticle")) continue
            val date = item.get("datePublished").stringValue() ?: continue
            if (date.length !in 10..40) continue
            val main = item.get("mainEntityOfPage")
            val links = listOfNotNull(item.get("url").stringValue(), main.stringValue(),
                main?.takeIf { it.isJsonObject }?.asJsonObject?.get("@id").stringValue())
            if (links.isNotEmpty()) {
                if (links.any { identity(it) != page }) continue
            } else if (title.isBlank() || item.get("headline").stringValue() != title.trim()) continue
            try {
                if (date.length == 10) dates.add(LocalDate.parse(date))
                else {
                    val timestamp = OffsetDateTime.parse(date)
                    localDays.add(timestamp.toLocalDate())
                    timestamps.add(timestamp.withOffsetSameInstant(ZoneOffset.UTC))
                }
            } catch (_: DateTimeException) {
                continue
            }
        }
    }
    if (dates.size > 1 || timestamps.size > 1) return ""
    if (timestamps.isEmpty()) return dates.singleOrNull()?.toString().orEmpty()
    if (dates.isNotEmpty() && dates.single() !in localDays) return ""
    return timestamps.single().toInstant().toString()
}
