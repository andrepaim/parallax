package dev.parallax.app.discovery.topic

import dev.parallax.app.account.withCancellableCall
import dev.parallax.app.discovery.PublicWeb
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class Trend(val title: String, val published: Long)

internal fun trendsUrl(region: String): String {
    require(region == "BR" || region == "US")
    return "https://trends.google.com/trending/rss?geo=$region"
}

internal fun parseTrends(xml: String, region: String, now: Instant): List<Trend> {
    require(xml.length <= 262144 && !xml.contains("<!DOCTYPE", ignoreCase = true))
    val feed = Jsoup.parse(xml, "", Parser.xmlParser())
    val channel = feed.select("rss > channel").single()
    require(channel.children().singleOrNull { it.tagName() == "link" }?.text() == trendsUrl(region))
    return channel.children().filter { it.tagName() == "item" }.take(40).mapNotNull { row ->
        fun value(name: String) = row.children().singleOrNull { it.tagName() == name }?.text()
        val title = value("title")?.trim() ?: return@mapNotNull null
        if (title.length !in 2..120 || title.none(Char::isLetterOrDigit) || title.any(Char::isISOControl)) return@mapNotNull null
        val stamp = runCatching { ZonedDateTime.parse(value("pubDate"), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }
            .getOrNull() ?: return@mapNotNull null
        if (stamp.isAfter(now.plusSeconds(300)) || stamp.isBefore(now.minusSeconds(48 * 3600))) return@mapNotNull null
        Trend(title, stamp.toEpochMilli())
    }.distinctBy { it.title.lowercase() }.take(10)
}

internal suspend fun regionalTrends(region: String) = withCancellableCall { register ->
    val request = Request.Builder().url(trendsUrl(region)).header("Accept", "text/xml, application/rss+xml")
        .header("User-Agent", "Parallax (RSS reader)").build()
    val call = PublicWeb.client.newCall(request)
    register(call)
    call.execute().use { response ->
        require(response.code == 200)
        val body = requireNotNull(response.body)
        require(body.contentType()?.subtype in setOf("rss+xml", "xml"))
        require(body.contentLength() <= 262144)
        val stream = body.source()
        require(!stream.request(262145))
        parseTrends(stream.readUtf8(), region, Instant.now())
    }
}

internal data class ActivityChange(val topic: FollowedTopic, val recent: TopicCheck, val prior: TopicCheck)

internal fun FollowedTopic.nextCompletedEnd(today: java.time.LocalDate): java.time.LocalDate? {
    val last = checks.first()
    val end = java.time.LocalDate.parse(last.end)
    val next = end.plusDays(days.toLong())
    if (last.partial || last.searchedAt < end.plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC)
            .toInstant().toEpochMilli()) return null
    return next.takeIf { it < today }
}

/** Overlapping search windows or incomplete results cannot support a change comparison. */
internal fun activityChanges(topics: List<FollowedTopic>): List<ActivityChange> = topics.mapNotNull { topic ->
    if (topic.paused || topic.muted || topic.checks.size < 2) return@mapNotNull null
    val (recent, prior) = topic.checks
    if (listOf(recent, prior).any { topic.query(java.time.LocalDate.parse(it.end)).start.toString() != it.start }) return@mapNotNull null
    if (listOf(recent, prior).any {
            it.searchedAt < java.time.LocalDate.parse(it.end).plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC)
                .toInstant().toEpochMilli()
        }) return@mapNotNull null
    if (recent.partial || prior.partial || prior.count < 3 || recent.count <= prior.count ||
        java.time.LocalDate.parse(prior.end).plusDays(1).toString() != recent.start) return@mapNotNull null
    ActivityChange(topic, recent, prior)
}.sortedByDescending { it.recent.count - it.prior.count }
