package dev.parallax.desk

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.*

/** The invented story from docs/design/desk.html, served with a stand-in AI and no network. Used by check-page.mjs. */
object Demo {
    private val now = System.currentTimeMillis()
    private fun source(id: Int, publisher: String, title: String, date: String, vararg sentences: String) =
        Source(id, "https://$publisher.example/$id", title, publisher, date, sentences.toList(), state = SourceState.READ, grouped = true, placed = true)

    val quarry = quarryAt(now)
    fun quarryAt(now: Long) = Story("quarry", now - 6 * DAY, Seed(Site.X, "https://x.com/tomasreyk/status/2063381", "", "@tomasreyk", "2026-12-09",
        listOf("Nine years of my commits are in Quarry.", "Today I learned they belong to a pricing strategy.")), Topic("Quarry changes its licence"),
        "Quarry left open source. A fork now has a foundation behind it.",
        Note("Quarry Labs moved its database to a licence that blocks competing cloud services.", listOf(Ref(1, 1))),
        listOf(source(1, "quarrylabs", "A new licence", "2026-12-08", "We are changing how Quarry is licensed.", "Starting with version 5, Quarry may not be offered as a competing hosted service.", "We can’t fund a team while others resell its work.", "About 12% of the current code came from outside."),
            source(2, "openletter", "Open letter", "2026-12-09", "To the board of Quarry Labs.", "We, 212 contributors, ask you to reverse this decision.", "I gave my work to a commons, not to a company.", "About 40% of commits came from outside the company."),
            source(3, "commons", "Commons Foundation", "2026-12-23", "The board voted on 23 December.", "OpenQuarry joins the Commons Foundation as an incubating project.", "No member can change the licence alone, and that includes us.", "<img src=x onerror=\"document.title='broken'\"> is not markup."),
            Source(4, "https://weekly.example/4", "Build Weekly", "weekly", state = SourceState.LIMITED, reason = "This page needs a subscription or sign-in.")),
        listOf(Thread("hn-1", Site.HACKER_NEWS, "https://news.ycombinator.com/item?id=1", "Quarry changes its licence", 80,
            listOf(Comment("11", "ann", "If you sell it, you should help pay for it."), Comment("12", "bob", "Hosting companies should pay their share.")), now, setOf("11", "12"))),
        listOf(Event(1, "2026-12-08", stated = true, title = "Quarry changes its licence", text = "Version 5 will forbid competing hosted services.", refs = listOf(Ref(1, 1)), addedAt = now - 5 * DAY),
            Event(2, "2026-12-09", stated = false, title = "Contributors publish an open letter", text = "212 people ask for the change to be reversed.", refs = listOf(Ref(2, 1)), addedAt = now - 5 * DAY),
            Event(3, "2026-12-23", stated = true, title = "A foundation adopts the fork", text = "OpenQuarry gets neutral ownership.", refs = listOf(Ref(3, 1), Ref(3, 3), Ref(2, 0)), addedAt = now - 3600_000, dated = listOf(Ref(2, 0)), passing = setOf(2), judged = setOf(Ref(3, 1), Ref(3, 3), Ref(2, 0)),
                relation = Note("Tomas Reyk, who wrote the post, signed the letter that asked for a neutral owner. The foundation now is one.", listOf(Ref(2, 1), Ref(3, 2))), relatedAt = now),
            Event(4, "2027-01-15", stated = true, planned = true, title = "Quarry 5 is due", text = "The first version under the new licence.", refs = listOf(Ref(1, 1)), addedAt = now - 5 * DAY, passing = setOf(1), judged = setOf(Ref(1, 1)),
                found = listOf(Reading("Quarry 5 release plan <b>", "https://quarrylabs.example/plan", "quarrylabs", "2026-12-10", official = true, found = true)), lookedAt = now, relatedAt = now)),
        "Was it fair for Quarry Labs to change the licence?",
        listOf(Position(11, "The company has to earn from it", "Cloud providers sold Quarry without paying for its development."), Position(12, "Contributors were promised open source", "People gave their work under terms the company then changed."),
            Position(13, "Who governs it matters more than the licence", "A single owner can always change the terms.")),
        listOf(Saying(21, 11, 1, Ref(1, 2), "Ines Calder, Quarry Labs", addedAt = now - 5 * DAY), Saying(22, 12, 2, Ref(2, 2), "Tomas Reyk, former maintainer", addedAt = now - 5 * DAY),
            Saying(23, 13, 3, Ref(3, 2), "Ada Lindqvist, Commons Foundation", addedAt = now - 3600_000)),
        listOf(Talk(11, "hn-1", listOf("11", "12"), "11", 1, now - 5 * DAY)), listOf(Note("Versions up to 4.8 stay open.", listOf(Ref(1, 1)))), listOf(Note("Whether large customers will move to the fork.", listOf(Ref(3, 1)))),
        listOf(Conflict("Share of outside work", "12%", Ref(1, 3), "40%", Ref(2, 3), "One counts surviving code and the other counts commits.")),
        builtAt = now - 4 * DAY, seenAt = now - 2 * DAY, checkedAt = now - 20 * 60_000, newsAt = now - 3600_000, nextId = 30)

    private val ai = object : Ai {
        override suspend fun search(task: Task, input: String) = JsonObject()
        override suspend fun ask(task: Task, input: String): JsonObject {
            delay(400)
            if (task.name == "answer") return JsonParser.parseString(if ("weather" in input.substringAfterLast("</data>")) """{"points":[],"missing":"the weather on the day"}"""
                else """{"points":[{"text":"Contributors asked Quarry Labs to reverse the decision.","refs":["2.1","2.2"]},{"text":"Some commenters say sellers should pay.","refs":["c1"]},{"text":"Made up.","refs":["9.9"]}],"missing":""}""").asJsonObject
            if (task.name != "name") return JsonObject()
            return JsonParser.parseString("""{"name":"Porto Claro votes to close its centre to cars","language":"en","searchLanguage":"en","country":"PT","queries":["porto claro cars"],"names":["Porto Claro"],"discussion":""}""").asJsonObject
        }
    }

    fun populate(store: Store) {
        store.add(quarry, parseLink(quarry.seed.url).key, now); store.schedule(Job("quarry", Step.SEARCH, now + 6 * 3_600_000L))
        val closed = Story("closed", now - DAY, Seed(Site.REDDIT, "https://www.reddit.com/r/a/comments/abcdef/"), needsText = true, problem = "Reddit didn’t let Parallax open this thread. Paste the post or the comments you want to keep.")
        store.add(closed, parseLink(closed.seed.url).key, now); store.dropJob("closed")
        // People disagree in a thread, but no report was found.
        val talk = quarry.copy(id = "talk", savedAt = now - 2 * DAY, headline = "Only a discussion", positions = quarry.positions.take(2), summary = null, sources = emptyList(), events = emptyList(), sayings = emptyList(), agreed = emptyList(), open = emptyList(), conflicts = emptyList(),
            talk = listOf(Talk(11, "hn-1", listOf("11"), "11", null, now - 5 * DAY), Talk(12, "hn-1", listOf("12"), "12", null, now - 5 * DAY)), seenAt = now)
        store.add(talk, null, now); store.dropJob("talk")
    }

    @JvmStatic fun main(args: Array<String>) {
        val store = Store(null)
        populate(store)
        val usage = Usage(store, store::settings); val monid = Monid({ null }, usage)
        lateinit var engine: Engine
        val server = Server(store, { engine }, usage, monid, args.firstOrNull()?.toInt() ?: 0)
        engine = Engine(store, Readers(monid), monid, ai, CoroutineScope(SupervisorJob() + Dispatchers.Default), changed = server::changed)
        engine.start(); server.start(); println("http://127.0.0.1:${server.port}")
        java.lang.Thread.currentThread().join()
    }
}
