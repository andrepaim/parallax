package dev.parallax.desk

import com.google.gson.Gson
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

data class Job(val story: String, val step: Step, val runAt: Long, val attempts: Int = 0)

/** One SQLite file. A step's result and the job's next step are saved together, so a restart never repeats or skips one. */
class Store(file: Path?, readOnly: Boolean = false) : Usage.Calls, AutoCloseable {
    private val gson = Gson()
    private val db: Connection

    init {
        db = if (readOnly) {
            // Keep a consistent snapshot across all counters, including commits still in the WAL.
            require(file != null && Files.isRegularFile(file)) { "No existing desk ledger." }
            org.sqlite.SQLiteConfig().apply { setReadOnly(true) }.createConnection("jdbc:sqlite:$file")
                .apply { autoCommit = false }
        } else open(file)
    }

    private fun open(file: Path?): Connection {
        if (file != null) {
            Files.createDirectories(file.parent)
            runCatching { Files.setPosixFilePermissions(file.parent, PosixFilePermissions.fromString("rwx------")) }
        }
        val db = DriverManager.getConnection("jdbc:sqlite:" + (file ?: ":memory:"))
        db.createStatement().use {
            it.execute("PRAGMA journal_mode=WAL")
            it.execute("PRAGMA synchronous=FULL")
            it.execute("PRAGMA busy_timeout=5000")
            it.execute("CREATE TABLE IF NOT EXISTS story(id TEXT PRIMARY KEY, link TEXT UNIQUE, saved_at INTEGER NOT NULL, deleted_at INTEGER, body TEXT NOT NULL)")
            it.execute("CREATE TABLE IF NOT EXISTS job(story TEXT PRIMARY KEY REFERENCES story(id) ON DELETE CASCADE, step TEXT NOT NULL, run_at INTEGER NOT NULL, attempts INTEGER NOT NULL)")
            it.execute("CREATE TABLE IF NOT EXISTS call(bucket TEXT NOT NULL, at INTEGER NOT NULL)")
            it.execute("CREATE INDEX IF NOT EXISTS call_at ON call(bucket, at)")
            it.execute("CREATE TABLE IF NOT EXISTS setting(name TEXT PRIMARY KEY, body TEXT NOT NULL)")
            it.execute("PRAGMA foreign_keys=ON")
        }
        if (file != null) runCatching { Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------")) }
        return db
    }

    private fun <T> query(sql: String, vararg values: Any?, read: (ResultSet) -> T): List<T> = db.prepareStatement(sql).use { statement ->
        values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeQuery().use { rows -> buildList { while (rows.next()) add(read(rows)) } }
    }
    private fun update(sql: String, vararg values: Any?): Int = db.prepareStatement(sql).use { statement ->
        values.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeUpdate()
    }
    private fun <T> transaction(block: () -> T): T {
        db.autoCommit = false
        try { return block().also { db.commit() } } catch (error: Throwable) { db.rollback(); throw error } finally { db.autoCommit = true }
    }
    private fun story(rows: ResultSet) = gson.fromJson(rows.getString("body"), Story::class.java)
    private fun putJob(job: Job) = update("INSERT OR REPLACE INTO job VALUES(?,?,?,?)", job.story, job.step.name, job.runAt, job.attempts)

    /** Returns the story already saved under [link], or saves [story]. */
    @Synchronized fun add(story: Story, link: String?, now: Long): Pair<Story, Boolean> = transaction {
        // An undone or deleted story does not stop the reader from saving the link again.
        if (link != null) update("DELETE FROM story WHERE link=? AND deleted_at IS NOT NULL", link)
        val existing = link?.let { l -> query("SELECT body FROM story WHERE link=?", l, read = ::story).firstOrNull() }
        if (existing != null) existing to false
        else {
            update("INSERT INTO story VALUES(?,?,?,NULL,?)", story.id, link, story.savedAt, gson.toJson(story))
            putJob(Job(story.id, Step.OPEN, now))
            story to true
        }
    }
    @Synchronized fun stories(): List<Story> = query("SELECT body FROM story WHERE deleted_at IS NULL ORDER BY saved_at DESC", read = ::story)
    @Synchronized fun get(id: String): Story? = query("SELECT body FROM story WHERE id=? AND deleted_at IS NULL", id, read = ::story).firstOrNull()

    /** Applies [change] to the current version, so the reader's own actions during a step are kept. */
    @Synchronized fun change(id: String, job: Job? = null, change: (Story) -> Story): Story? = transaction {
        val changed = get(id)?.let(change) ?: return@transaction null
        update("UPDATE story SET body=? WHERE id=?", gson.toJson(changed), id)
        if (job != null) putJob(job)
        changed
    }
    /** The job stays with the story but does not run, so an undo continues exactly where the story was. */
    @Synchronized fun delete(id: String, now: Long) = update("UPDATE story SET deleted_at=? WHERE id=?", now, id) > 0
    @Synchronized fun restore(id: String) = update("UPDATE story SET deleted_at=NULL WHERE id=? AND deleted_at IS NOT NULL", id) > 0
    @Synchronized fun purge(before: Long) {
        update("DELETE FROM story WHERE deleted_at < ?", before)
        update("DELETE FROM call WHERE at < ?", before)
    }

    @Synchronized fun jobs(): List<Job> = query("SELECT job.* FROM job JOIN story ON story.id=job.story WHERE deleted_at IS NULL ORDER BY run_at") {
        Job(it.getString("story"), Step.valueOf(it.getString("step")), it.getLong("run_at"), it.getInt("attempts"))
    }
    @Synchronized fun job(id: String) = jobs().firstOrNull { it.story == id }
    @Synchronized fun schedule(job: Job) { putJob(job) }
    @Synchronized fun dropJob(id: String) { update("DELETE FROM job WHERE story=?", id) }

    @Synchronized override fun count(bucket: String, since: Long) = query("SELECT COUNT(*) FROM call WHERE bucket=? AND at>?", bucket, since) { it.getInt(1) }.single()
    @Synchronized override fun oldest(bucket: String, since: Long) =
        query("SELECT MIN(at) FROM call WHERE bucket=? AND at>?", bucket, since) { row -> row.getLong(1).takeIf { it > 0 } }.single()
    @Synchronized override fun add(bucket: String, at: Long) { update("INSERT INTO call VALUES(?,?)", bucket, at) }

    @Synchronized fun settings(): Settings = query("SELECT body FROM setting WHERE name='limits'") { gson.fromJson(it.getString(1), Settings::class.java) }.firstOrNull() ?: Settings()
    @Synchronized fun save(settings: Settings) { update("INSERT OR REPLACE INTO setting VALUES('limits',?)", gson.toJson(settings)) }
    @Synchronized override fun close() = db.close()
}
