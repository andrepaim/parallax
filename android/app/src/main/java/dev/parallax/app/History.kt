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
    return previous.copy(notes = (listOf("This article changed. Showing your saved comparison. Open Updates in Compare to check for developments.") + previous.notes).distinct())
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

internal const val PREVIOUS_LIMIT = 5

internal class History(context: Context, name: String = "reader.db") : SQLiteOpenHelper(context, name, null, 4) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE story(id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, body TEXT NOT NULL)")
        onUpgrade(db, 1, 4)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE story ADD COLUMN followed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE snapshot(id INTEGER PRIMARY KEY, url TEXT NOT NULL, body TEXT NOT NULL)")
            db.execSQL("CREATE INDEX snapshot_url ON snapshot(url, id)")
        }
        if (oldVersion < 3) db.createLibrary()
        if (oldVersion < 4) db.createReaderTools()
    }

    private fun stories(query: String, vararg args: String): List<Story> =
        readableDatabase.rawQuery(query, args).use { cursor ->
            buildList { while (cursor.moveToNext()) add(decodeStory(cursor.getString(0))) }
        }

    fun library() = readableDatabase.readLibrary()
    fun organize(edit: LibraryEdit) = transaction { editLibrary(edit) }

    fun all() = stories("SELECT body FROM story ORDER BY id DESC")

    fun previous(url: String) = stories("SELECT body FROM snapshot WHERE url=? ORDER BY id", url)

    private fun transaction(change: SQLiteDatabase.() -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.change()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun save(story: Story, archive: Boolean = false) = transaction {
        check(!story.demo)
        val url = story.seed.url
        if (archive) {
            // Copy the immutable previous row before replacing it. Never nest histories in JSON.
            execSQL("INSERT INTO snapshot(url, body) SELECT url, body FROM story WHERE url=?", arrayOf(url))
            execSQL("DELETE FROM snapshot WHERE url=? AND id NOT IN " +
                "(SELECT id FROM snapshot WHERE url=? ORDER BY id DESC LIMIT $PREVIOUS_LIMIT)", arrayOf(url, url))
        }
        replaceOrThrow("story", null, ContentValues().apply {
            put("url", url)
            put("body", encodeStory(story))
            put("followed", story.followed)
            put("has_pdf", story.documents?.records.orEmpty().any { it.kind == RecordKind.IMPORTED_PDF })
        })
        if (archive) execSQL("UPDATE mark SET percent=0 WHERE url=?", arrayOf(url))
        pruneHistory()
    }

    // Enrich an existing row in place. Automatic work must neither move the story to the
    // front of the library nor bring it back if it was deleted or rotated out.
    fun enrich(story: Story): Boolean {
        val body = encodeStory(story)
        if (body.toByteArray().size > 1_450_000) throw java.io.IOException("Story too large.")
        return writableDatabase.update("story", ContentValues().apply { put("body", body) },
            "url=?", arrayOf(story.seed.url)) == 1
    }

    fun remove(url: String) = transaction {
        delete("snapshot", "url=?", arrayOf(url))
        delete("story", "url=?", arrayOf(url))
        delete("member", "url=?", arrayOf(url))
        delete("mark", "url=?", arrayOf(url))
        delete("reading_queue", "url=?", arrayOf(url))
        delete("highlight", "url=?", arrayOf(url))
    }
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
        entities = listOf(EntityHint(json.getString("agency"), emptyList(), "Organization"))).withSamplePerspectives().withSampleResearch()
}
