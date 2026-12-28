package dev.parallax.desk

import com.google.gson.Gson
import java.nio.file.Files
import java.nio.file.Path

/** Generate the database and expected JSON with the same code as the running desk. */
object ReadContract {
    @JvmStatic fun main(args: Array<String>) {
        val now = 1_800_000_000_000L
        val folder = Files.createDirectories(Path.of(args.single()))
        val demo = folder.resolve("demo.db")
        Files.deleteIfExists(demo)
        Store(demo).use(Demo::populate)
        val file = folder.resolve("fixture.db")
        Files.deleteIfExists(file)
        Store(file).use { store ->
            val article = Demo.quarryAt(now).copy(asked = listOf(
                Question(30, "What changed?", now - 100, now - 50, listOf(
                    Point("The license changed.", listOf(Ref(1, 1), Ref(2, 0)), dated = listOf(Ref(2, 0))),
                    Point("Unavailable.", listOf(Ref(4, 0))),
                    Point("Discussion.", comments = listOf(Said("hn-1", "11")))),
                    read = setOf(1), known = setOf(1, 2)),
                Question(31, "What happens next?", now)))
            val provisional = Story("early", now - DAY, Seed(Site.ARTICLE, "https://news.bbc.co.uk/report", "A report"),
                sources = article.sources + Source(5), problem = "Waiting for another source.")
            val closed = Story("closed", now - 2 * DAY, Seed(Site.REDDIT, "https://www.reddit.com/comments/abcdef/"),
                needsText = true, problem = "Paste the post.")
            val pasted = Story("paste", now, Seed(Site.TEXT, sentences = listOf("A first sentence.", "The next.")))
            for (story in listOf(article, provisional, closed, pasted)) {
                store.add(story, null, now)
                store.dropJob(story.id)
            }
            store.schedule(Job(article.id, Step.SEARCH, now + DAY, 1))
            store.schedule(Job(provisional.id, Step.GROUP, now))
            store.add(Story("removed", now), null, now)
            store.delete("removed", now)

            val stories = store.stories()
            val rows = stories.map { it.row(store.job(it.id), false) }.ordered()
            val views = stories.associate { it.id to it.view(store.job(it.id), false, now) }
            val replies = mapOf("at" to now, "desk" to mapOf("rows" to rows, "search" to false), "stories" to views)
            Files.writeString(folder.resolve("replies.json"), Gson().toJson(replies))
        }
    }
}
