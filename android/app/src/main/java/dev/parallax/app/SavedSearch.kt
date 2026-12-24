package dev.parallax.app

import android.database.sqlite.SQLiteDatabase

data class SavedSearch(val id: Long, val name: String, val query: LibraryQuery)

internal fun LibraryQuery.searchError(shelves: List<Shelf>): String? = when {
    shelf != null && shelves.none { it.id == shelf } -> "This collection is unavailable. Choose another collection or clear the filters."
    else -> dateError()
}

internal fun LibraryQuery.hasCriteria() = shelf != null || evidence != EvidenceFilter.ANY ||
    listOf(text, publisher, language, from, until).any { it.isNotBlank() }

internal fun SQLiteDatabase.createSavedSearches() {
    execSQL("""CREATE TABLE saved_search(
        id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, normalized TEXT UNIQUE NOT NULL,
        shelf_id INTEGER, words TEXT NOT NULL, publisher TEXT NOT NULL, language TEXT NOT NULL,
        date_from TEXT NOT NULL, date_until TEXT NOT NULL, evidence TEXT NOT NULL)""")
}

internal fun SQLiteDatabase.saveSearch(name: String, query: LibraryQuery) {
    val clean = name.cleanName()
    if (clean.folded().isEmpty() || !query.hasCriteria() || query.dateError() != null) return
    // A collection may have been deleted since the editor opened. Only an explicit null means all collections.
    execSQL("""INSERT OR IGNORE INTO saved_search
        (name,normalized,shelf_id,words,publisher,language,date_from,date_until,evidence)
        SELECT ?,?,?,?,?,?,?,?,? WHERE ? IS NULL OR EXISTS(SELECT 1 FROM shelf WHERE id=?)""",
        arrayOf<Any?>(clean, clean.folded(), query.shelf, query.text, query.publisher, query.language,
            query.from, query.until, query.evidence.name, query.shelf, query.shelf))
}

internal fun SQLiteDatabase.readSavedSearches(): List<SavedSearch> = buildList {
    rawQuery("""SELECT id,name,shelf_id,words,publisher,language,date_from,date_until,evidence
        FROM saved_search WHERE shelf_id IS NULL OR shelf_id IN (SELECT id FROM shelf) ORDER BY normalized""", null).use { row ->
        while (row.moveToNext()) {
            val shelf = if (row.isNull(2)) null else row.getLong(2)
            val evidence = EvidenceFilter.entries.firstOrNull { it.name == row.getString(8) } ?: continue
            // Paging belongs to the current screen. Each rerun starts with the first page.
            val query = LibraryQuery(row.getString(3), shelf, row.getString(4), row.getString(5),
                row.getString(6), row.getString(7), evidence)
            add(SavedSearch(row.getLong(0), row.getString(1), query))
        }
    }
}

internal fun SQLiteDatabase.removeSearch(id: Long) {
    delete("saved_search", "id=?", arrayOf(id.toString()))
}

internal fun SQLiteDatabase.removeShelfSearches(shelfId: Long) {
    delete("saved_search", "shelf_id=?", arrayOf(shelfId.toString()))
}
