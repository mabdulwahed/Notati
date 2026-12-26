package io.github.mabdulwahed.notati.desktop

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.mabdulwahed.notati.data.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File

private const val VERSION = 1

/**
 * The notes on this computer, in SQLite. A note, folder or label is kept as the JSON that OneDrive has of it. Only the store's thread comes
 * here. Opened when it is first asked for something.
 */
class NotesFile(private val file: File) : Shelf, Records {
    private val opened = lazy {
        file.parentFile.mkdirs()
        BundledSQLiteDriver().open(file.path).apply {
            // Each change is on the disk once it is written, also if the power goes the next moment.
            for (one in listOf("PRAGMA journal_mode=WAL", "PRAGMA synchronous=FULL", "PRAGMA busy_timeout=3000")) prepare(one).use { it.step() }
            val version = prepare("PRAGMA user_version").use { it.step(); it.getLong(0) }
            check(version <= VERSION) { "The notes were kept by a newer Notati" }
            if (version == 0L) {
                execSQL("BEGIN IMMEDIATE")
                for (table in listOf("notes", "folders", "labels")) execSQL("CREATE TABLE IF NOT EXISTS $table (id TEXT PRIMARY KEY NOT NULL, json TEXT NOT NULL)")
                execSQL("CREATE TABLE IF NOT EXISTS versions (id TEXT PRIMARY KEY NOT NULL, noteId TEXT NOT NULL, at TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, text TEXT NOT NULL)")
                execSQL("CREATE INDEX IF NOT EXISTS versions_of ON versions (noteId, at)")
                execSQL("CREATE TABLE IF NOT EXISTS gone (id TEXT PRIMARY KEY NOT NULL)")
                execSQL("PRAGMA user_version = $VERSION")
                execSQL("COMMIT")
            }
        }
    }
    private val db: SQLiteConnection get() = opened.value

    override fun records(): Records = this

    private var inside = false
    override fun together(work: () -> Unit) {
        if (inside) return work()
        db.execSQL("BEGIN IMMEDIATE")
        inside = true
        try { work(); db.execSQL("COMMIT") } catch (e: Throwable) { runCatching { db.execSQL("ROLLBACK") }; throw e } finally { inside = false }
    }

    fun close() { if (opened.isInitialized()) db.close() }

    private fun <T> read(sql: String, vararg with: String, each: (SQLiteStatement) -> T): List<T> = db.prepare(sql).use { s ->
        with.forEachIndexed { i, value -> s.bindText(i + 1, value) }
        buildList { while (s.step()) add(each(s)) }
    }
    private fun run(sql: String, vararg with: String) { read(sql, *with) {} }
    private fun json(s: SQLiteStatement) = Json.parseToJsonElement(s.getText(0)).jsonObject
    private fun delete(table: String, column: String, ids: List<String>) = together { for (id in ids) run("DELETE FROM $table WHERE $column = ?", id) }

    override fun noteIds() = read("SELECT id FROM notes") { it.getText(0) }
    override fun note(id: String) = read("SELECT json FROM notes WHERE id = ?", id) { Note.of(json(it)) }.firstOrNull()
    override fun put(notes: List<Note>) = together { for (n in notes) run("INSERT OR REPLACE INTO notes VALUES (?, ?)", n.id, n.toJson().toString()) }
    override fun deleteNotes(ids: List<String>) = delete("notes", "id", ids)

    override fun folders() = read("SELECT json FROM folders") { Folder.of(json(it)) }
    override fun putFolders(folders: List<Folder>) = together { for (f in folders) run("INSERT OR REPLACE INTO folders VALUES (?, ?)", f.id, f.toJson().toString()) }
    override fun deleteFolder(id: String) = delete("folders", "id", listOf(id))

    override fun labels() = read("SELECT json FROM labels") { Label.of(json(it)) }
    override fun putLabels(labels: List<Label>) = together { for (l in labels) run("INSERT OR REPLACE INTO labels VALUES (?, ?)", l.id, l.toJson().toString()) }
    override fun deleteLabel(id: String) = delete("labels", "id", listOf(id))

    // The one written last comes first, also where two are of the same moment.
    override fun versionIds(noteId: String) = read("SELECT id FROM versions WHERE noteId = ? ORDER BY at DESC, rowid DESC", noteId) { it.getText(0) }
    override fun versions(noteId: String) = read("SELECT id, noteId, at, title, body, text FROM versions WHERE noteId = ? ORDER BY at DESC, rowid DESC", noteId) {
        Version(it.getText(0), it.getText(1), it.getText(2), it.getText(3), it.getText(4), it.getText(5))
    }
    override fun lastVersionAt(noteId: String) = read("SELECT at FROM versions WHERE noteId = ? ORDER BY at DESC LIMIT 1", noteId) { it.getText(0) }.firstOrNull()
    override fun hasVersion(noteId: String, title: String, body: String) = read("SELECT 1 FROM versions WHERE noteId = ? AND title = ? AND body = ? LIMIT 1", noteId, title, body) {}.isNotEmpty()
    override fun inVersions(part: String) = read("SELECT 1 FROM versions WHERE instr(body, ?) > 0 LIMIT 1", part) {}.isNotEmpty()
    override fun add(version: Version) = with(version) { run("INSERT OR REPLACE INTO versions VALUES (?, ?, ?, ?, ?, ?)", id, noteId, at, title, body, text) }
    override fun deleteVersions(ids: List<String>) = delete("versions", "id", ids)
    override fun deleteVersionsOf(noteIds: List<String>) = delete("versions", "noteId", noteIds)

    override fun gone() = read("SELECT id FROM gone") { it.getText(0) }
    override fun putGone(ids: List<Gone>) = together { for (one in ids) run("INSERT OR REPLACE INTO gone VALUES (?)", one.id) }
    override fun dropGone(ids: List<String>) = delete("gone", "id", ids)
}
