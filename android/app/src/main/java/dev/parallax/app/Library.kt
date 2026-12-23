package dev.parallax.app

import android.database.sqlite.SQLiteDatabase
import java.text.Normalizer
import java.util.Locale

data class Shelf(val id: Long, val name: String)
data class ReadingMark(val bookmarked: Boolean = false, val tags: List<String> = emptyList(),
                       val percent: Int = 0, val shelves: Set<Long> = emptySet())
data class Library(val shelves: List<Shelf> = emptyList(), val marks: Map<String, ReadingMark> = emptyMap()) {
    operator fun get(url: String) = marks[url] ?: ReadingMark()
    fun stories(id: Long, history: List<Story>) = history.filter { id in get(it.seed.url).shelves }
}

sealed interface LibraryEdit {
    data class Create(val name: String, val addUrl: String? = null) : LibraryEdit
    data class Rename(val id: Long, val name: String) : LibraryEdit
    data class Remove(val id: Long) : LibraryEdit
    data class Include(val id: Long, val url: String, val include: Boolean) : LibraryEdit
    data class Bookmark(val url: String, val value: Boolean) : LibraryEdit
    data class Tags(val url: String, val tags: List<String>) : LibraryEdit
    data class Progress(val url: String, val percent: Int) : LibraryEdit
}

private val accents = Regex("\\p{M}+")
private val spaces = Regex("\\s+")
internal fun String.folded() = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(accents, "").replace(spaces, " ").trim()
internal fun String.cleanName() = replace(spaces, " ").trim().take(60)
internal fun String.tagList() = split(',').map { it.cleanName().take(30) }.filter(String::isNotEmpty)
    .distinctBy { it.folded() }.take(12)

internal fun SQLiteDatabase.createLibrary() {
    execSQL("ALTER TABLE story ADD COLUMN has_pdf INTEGER NOT NULL DEFAULT 0")
    execSQL("CREATE TABLE shelf(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, normalized TEXT UNIQUE NOT NULL)")
    execSQL("CREATE TABLE member(shelf_id INTEGER NOT NULL, url TEXT NOT NULL, PRIMARY KEY(shelf_id,url))")
    execSQL("CREATE INDEX membership ON member(url)")
    execSQL("CREATE TABLE mark(url TEXT PRIMARY KEY, bookmarked INTEGER NOT NULL DEFAULT 0, tags TEXT NOT NULL DEFAULT '', percent INTEGER NOT NULL DEFAULT 0)")
}

internal fun SQLiteDatabase.readLibrary(): Library {
    val shelves = mutableListOf<Shelf>()
    rawQuery("SELECT id,name FROM shelf ORDER BY normalized", null).use {
        while (it.moveToNext()) shelves.add(Shelf(it.getLong(0), it.getString(1)))
    }
    val marks = mutableMapOf<String, ReadingMark>()
    rawQuery("SELECT url,bookmarked,tags,percent FROM mark", null).use {
        while (it.moveToNext()) marks[it.getString(0)] = ReadingMark(it.getInt(1) != 0, it.getString(2).tagList(), it.getInt(3))
    }
    rawQuery("SELECT shelf_id,url FROM member", null).use {
        while (it.moveToNext()) {
            val url = it.getString(1)
            val mark = marks[url] ?: ReadingMark()
            marks[url] = mark.copy(shelves = mark.shelves + it.getLong(0))
        }
    }
    return Library(shelves, marks)
}

internal fun SQLiteDatabase.editLibrary(edit: LibraryEdit) {
    fun include(id: Long, url: String) = execSQL(
        "INSERT OR IGNORE INTO member SELECT shelf.id,story.url FROM shelf,story WHERE shelf.id=? AND story.url=?",
        arrayOf<Any>(id, url))
    fun mark(url: String, column: String, value: Any) {
        execSQL("INSERT OR IGNORE INTO mark(url) SELECT url FROM story WHERE url=?", arrayOf(url))
        execSQL("UPDATE mark SET $column=? WHERE url=?", arrayOf(value, url))
    }
    when (edit) {
        is LibraryEdit.Create -> {
            val name = edit.name.cleanName()
            if (name.folded().isEmpty()) return
            execSQL("INSERT OR IGNORE INTO shelf(name,normalized) VALUES (?,?)", arrayOf(name, name.folded()))
            if (edit.addUrl != null) rawQuery("SELECT id FROM shelf WHERE normalized=?", arrayOf(name.folded())).use {
                if (it.moveToFirst()) include(it.getLong(0), edit.addUrl)
            }
        }
        is LibraryEdit.Rename -> {
            val name = edit.name.cleanName()
            if (name.folded().isNotEmpty()) execSQL("UPDATE OR IGNORE shelf SET name=?,normalized=? WHERE id=?",
                arrayOf<Any>(name, name.folded(), edit.id))
        }
        is LibraryEdit.Remove -> {
            delete("member", "shelf_id=?", arrayOf(edit.id.toString()))
            delete("shelf", "id=?", arrayOf(edit.id.toString()))
        }
        is LibraryEdit.Include -> if (edit.include) include(edit.id, edit.url)
            else execSQL("DELETE FROM member WHERE shelf_id=? AND url=?", arrayOf<Any>(edit.id, edit.url))
        is LibraryEdit.Bookmark -> mark(edit.url, "bookmarked", if (edit.value) 1 else 0)
        is LibraryEdit.Tags -> mark(edit.url, "tags", edit.tags.joinToString(",").tagList().joinToString(","))
        is LibraryEdit.Progress -> mark(edit.url, "percent", edit.percent.coerceIn(0, 100))
    }
}

internal fun SQLiteDatabase.pruneHistory() {
    // Organized articles and stories with imported documents remain available offline.
    val eligible = "followed=0 AND has_pdf=0 AND url NOT IN (SELECT url FROM member) " +
        "AND url NOT IN (SELECT url FROM mark WHERE bookmarked=1 OR tags!='')"
    execSQL("DELETE FROM story WHERE $eligible AND id NOT IN (SELECT id FROM story WHERE $eligible ORDER BY id DESC LIMIT 30)")
    for (table in listOf("snapshot", "mark", "member")) {
        execSQL("DELETE FROM $table WHERE url NOT IN (SELECT url FROM story)")
    }
}
