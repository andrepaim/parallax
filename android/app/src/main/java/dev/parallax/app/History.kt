package dev.parallax.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import org.json.JSONObject

private val codec = Gson()
internal fun encodeStory(story: Story): String = codec.toJson(story)
internal fun decodeStory(json: String): Story = codec.fromJson(json, Story::class.java)

// A saved comparison refers to particular sentence positions in an immutable snapshot.
internal fun storyForRead(article: Article, saved: List<Story>): Story {
    val previous = saved.firstOrNull { it.seed.url == article.url } ?: return Story(article)
    if (previous.seed == article) return previous
    if (!previous.hasComparison) return Story(article)
    return previous.copy(notes = (listOf("This article changed. Showing your saved comparison. Open the original for updates, or remove this copy from history and read it again.") + previous.notes).distinct())
}

internal fun comparisonForSave(previous: Story, result: Story): Story {
    val lostClaims = previous.claims.isNotEmpty() && result.claims.isEmpty()
    if (lostClaims || (previous.hasComparison && !result.hasComparison)) {
        return previous.copy(notes = listOf("Kept the last comparison.") + result.notes)
    }
    // A refresh can reorder, replace or edit a report. Passage indices are snapshot-specific.
    return if (previous.seed == result.seed && previous.sources == result.sources && result.perspectives == null)
        result.copy(perspectives = previous.perspectives)
    else result
}

internal class History(context: Context) : SQLiteOpenHelper(context, "reader.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE story(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, body TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unknown reader version")

    fun all(): List<Story> = readableDatabase.rawQuery("SELECT body FROM story ORDER BY id DESC", null).use {
        buildList { while (it.moveToNext()) add(decodeStory(it.getString(0))) }
    }

    fun save(story: Story) {
        check(!story.demo)
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.replaceOrThrow("story", null, ContentValues().apply {
                put("url", story.seed.url)
                put("body", encodeStory(story))
            })
            db.execSQL("DELETE FROM story WHERE id NOT IN (SELECT id FROM story ORDER BY id DESC LIMIT 30)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun remove(url: String) { writableDatabase.delete("story", "url=?", arrayOf(url)) }
}

/** Read the same edition that Pronto compiles for the reference reader. Null means no passage. */
internal fun edition(text: String): Story {
    val json = JSONObject(text)
    val statements = json.getJSONArray("claims")
    val outlets = json.getJSONArray("outlets")
    val rows = List(statements.length()) { statements.getJSONObject(it) }
    val extra = json.getJSONObject("additional")
    val publisher = extra.getInt("source")
    val sources = List(outlets.length()) { j ->
        val name = outlets.getString(j)
        Article("", name, name, "", rows.map { row ->
            val passages = row.getJSONArray("passages")
            if (passages.isNull(j)) "" else passages.getString(j)
        } + if (j == publisher) listOf(extra.getString("text")) else emptyList())
    }
    val claims = rows.mapIndexed { i, row ->
        Claim(i, sources.mapIndexed { j, article ->
            Evidence(j, i.takeIf { article.sentences[i].isNotEmpty() }, Relation.valueOf(row.getJSONArray("relations").getString(j)))
        }, exampleExplanation = row.getString("explanation"))
    }
    val seed = Article("", json.getString("title"), json.getString("publisher"), "", rows.map { it.getString("text") })
    return Story(seed, sources, claims, json.getString("summary"),
        listOf("The Metro Ledger cites the Harbor Post. Both reports share a source."), demo = true,
        additions = listOf(Detail(publisher, rows.size, seedNotFound = true)),
        entities = listOf(EntityHint(json.getString("agency"), emptyList(), "Organization"))).withSamplePerspectives()
}
