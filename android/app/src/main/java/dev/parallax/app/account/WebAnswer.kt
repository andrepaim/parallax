// SPDX-License-Identifier: GPL-3.0-only
// Adapted for Parallax; source provenance is in ATTRIBUTION.md in this directory.
package dev.parallax.app.account

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

data class WebLink(val start: Int, val url: String) {
    // Use the destination itself for the label, even when loading a restored backup.
    val label: String = run {
        require(url.length <= 4096 && safeCitationUrl(url) == url)
        "[${requireNotNull(URI(url).host)}]"
    }
}

data class WebAnswer(val text: String, val links: List<WebLink>, val omittedCitations: Int = 0) {
    init {
        require(text.length in 1..16000 && links.size in 1..32)
        var end = 0
        for (link in links) {
            require(link.start >= end && text.startsWith(link.label, link.start))
            end = link.start + link.label.length
        }
    }

    fun metadata(episodeLength: Int) = JSONObject().put("episodeLength", episodeLength)
        .put("webLinks", JSONArray(links.map { JSONObject().put("start", it.start).put("url", it.url) }))

    companion object {
        const val SEPARATOR = "\n\nFrom the web\n"

        fun read(reply: String, metadata: JSONObject): WebAnswer {
            val at = metadata.getInt("episodeLength")
            require(reply.startsWith(SEPARATOR, at))
            val links = metadata.getJSONArray("webLinks")
            require(links.length() in 1..32)
            return WebAnswer(reply.substring(at + SEPARATOR.length), List(links.length()) {
                val item = links.getJSONObject(it)
                WebLink(item.getInt("start"), item.getString("url"))
            })
        }
    }
}

private data class Citation(val start: Int, val end: Int, val url: String)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

/** Use the final annotated message, never partial text, tool queries or addresses written in prose. */
internal fun parseWebAnswer(output: JSONArray, allowCitationOverflow: Boolean = false): WebAnswer {
    val items = output.objects()
    val search = items.indexOfLast { it.optString("type") == "web_search_call" && it.optString("status") == "completed" }
    require(search >= 0)
    val message = items.drop(search + 1).last { it.optString("type") == "message" && it.optString("role") == "assistant" }
    val part = message.getJSONArray("content").objects().single { it.optString("type") == "output_text" }
    val raw = part.getString("text")
    require(raw.length in 1..12000)
    val annotated = part.optJSONArray("annotations")?.objects().orEmpty().filter { it.optString("type") == "url_citation" }
    val limit = if (allowCitationOverflow) 64 else 32
    require(annotated.size <= limit)
    val annotations = if (annotated.isEmpty()) markdownCitations(raw, items) else annotated.map {
        // Provider character ranges are relative to this content part. Compose uses UTF-16 offsets.
        Citation(raw.offsetByCodePoints(0, it.getInt("start_index")), raw.offsetByCodePoints(0, it.getInt("end_index")), it.getString("url"))
    }
    require(annotations.size in 1..limit)
    val text = StringBuilder()
    val links = mutableListOf<WebLink>()
    var cursor = 0
    // The Lab only ranks links. Keep the WebAnswer limit and original citation order
    // even when a completed search includes more annotations than the reader displays.
    for (group in annotations.sortedBy { it.start }.take(32).groupBy { it.start to it.end }.values) {
        val (start, end) = group.first()
        require(start >= cursor && end > start)
        text.append(raw, cursor, start)
        val span = raw.substring(start, end)
        // A range may cover the claim itself instead of just a citation marker.
        val marker = span.trim().removeSurrounding("(", ")")
        if (!marker.startsWith("[") && !marker.startsWith("https://") && !marker.startsWith("http://")) text.append(span)
        for (citation in group.distinctBy { it.url }) {
            if (text.isNotEmpty() && !text.last().isWhitespace()) text.append(' ')
            val link = WebLink(text.length, citation.url)
            links.add(link)
            text.append(link.label)
        }
        cursor = end
    }
    text.append(raw.substring(cursor))
    return WebAnswer(text.toString(), links, (annotations.size - 32).coerceAtLeast(0))
}

/** When annotations are absent, only link addresses independently recorded by the search tool. */
private fun markdownCitations(raw: String, items: List<JSONObject>): List<Citation> {
    val consulted = buildSet {
        for (item in items) {
            if (item.optString("type") != "web_search_call" || item.optString("status") != "completed") continue
            val action = item.optJSONObject("action") ?: continue
            add(action.optString("url"))
            action.optJSONArray("sources")?.objects()?.forEach { add(it.optString("url")) }
        }
    }
    return Regex("""\[[^\]\n]{1,500}]\((https?://[^\s)]+)\)""").findAll(raw).map { match ->
        val url = match.groupValues[1]
        require(url in consulted)
        Citation(match.range.first, match.range.last + 1, url)
    }.toList()
}

private fun safeCitationUrl(raw: String): String? {
    if (raw.isBlank() || raw.any { it.isWhitespace() || it.isISOControl() || it in "<>\"" }) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    return raw.takeIf { uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null }
}
