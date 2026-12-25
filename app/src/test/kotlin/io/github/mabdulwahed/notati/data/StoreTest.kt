package io.github.mabdulwahed.notati.data

import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class StoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun store(home: File = folder.newFolder(), first: List<Note> = emptyList()) = Store(
        Room.databaseBuilder(ApplicationProvider.getApplicationContext(), NotesDatabase::class.java, File(home, "db").path).build(), home, "me",
    ) { android.os.Handler(Looper.getMainLooper()).post(it) }.also { it.load { first }; it.settle() }

    /** Waits for what was asked to be written, and for what comes of it on screen. */
    private fun Store.settle() = repeat(2) { runBlocking { write { }.await() }; shadowOf(Looper.getMainLooper()).idle() }

    private fun zip(vararg files: Pair<String, String>) = folder.newFile().also { f ->
        ZipOutputStream(f.outputStream()).use { z -> for ((name, text) in files) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() } }
    }

    @Test fun `the database of an earlier version is opened with its notes`() {
        val home = folder.newFolder()
        val old = store(home); old.save(Note("n", "note")); old.settle()
        val path = File(home, "db").path
        android.database.sqlite.SQLiteDatabase.openDatabase(path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db ->
            val schema = Json.parseToJsonElement(File("schemas/io.github.mabdulwahed.notati.data.NotesDatabase/1.json").readText()).jsonObject.getValue("database").jsonObject
            db.execSQL("DROP TABLE gone"); db.execSQL("UPDATE room_master_table SET identity_hash = '${schema.getValue("identityHash").jsonPrimitive.content}'"); db.version = 1
        }
        val new = store(home)
        assertEquals("note", new.note("n")?.title)
        new.deleteForever(new.notes); new.settle()
        assertEquals(setOf("n"), store(home).gone)
    }

    @Test fun `a very long note is opened again, with its earlier versions`() {
        val home = folder.newFolder()
        val store = store(home)
        val long = "ملاحظة طويلة ".repeat(60_000)
        store.save(listOf(Note("long", "طويلة", "<p>$long</p>", long), Note("n", "قصيرة"))); store.settle()
        val again = store(home)
        assertTrue(again.loaded); assertFalse(again.unread)
        assertEquals(long, again.note("long")!!.text); assertEquals("<p>$long</p>", again.note("long")!!.body)
        again.save(again.note("long")!!.copy(body = "<p>x</p>", text = "x")); again.settle()
        again.save(again.note("long")!!.copy(body = "<p>xy</p>", text = "xy")); again.settle()
        assertFalse(again.failed)
        assertEquals(long, runBlocking { again.versions("long").await() }.last().text)
        assertEquals("xy", store(home).note("long")!!.text)
    }

    private fun sql(home: File, vararg lines: String) = android.database.sqlite.SQLiteDatabase.openDatabase(File(home, "db").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { db -> lines.forEach(db::execSQL) }

    @Test fun `one note that can't be read keeps the others from nobody`() {
        val home = folder.newFolder()
        store(home).run { save(listOf(Note("a", "one"), Note("b", "two"))); settle() }
        sql(home, "UPDATE notes SET attachments = 'x' WHERE id = 'a'")
        val again = store(home)
        assertTrue(again.loaded && again.unread); assertEquals(listOf("b"), again.notes.map { it.id })
        again.save(Note("a", "from OneDrive")); again.settle()
        assertEquals(setOf("from OneDrive", "two"), store(home).notes.map { it.title }.toSet())
    }

    @Test fun `a database that can't be opened is told of, and tried again`() {
        val home = folder.newFolder()
        store(home).run { save(Note("a", "one")); settle() }
        sql(home, "PRAGMA user_version = 99")
        val again = store(home)
        assertTrue(again.unopened); assertFalse(again.loaded)
        sql(home, "PRAGMA user_version = 2")
        again.load(); again.settle()
        assertTrue(again.loaded); assertFalse(again.unopened); assertEquals("one", again.note("a")!!.title)
    }

    @Test fun `what a full phone did not store is stored once there is room`() {
        val home = folder.newFolder()
        val store = store(home)
        sql(home, "CREATE TRIGGER full BEFORE INSERT ON notes BEGIN SELECT RAISE(ABORT, 'full'); END")
        store.save(Note("a", "one")); store.settle(); assertTrue(store.failed)
        runBlocking { store.retry() }
        assertEquals(emptyList<Note>(), store(home).notes)
        sql(home, "DROP TRIGGER full")
        runBlocking { store.retry() }
        assertEquals("one", store(home).note("a")?.title)
    }

    private val backup = """{"app":"notati","format":1,"notes":[
        {"id":"a","title":"أولى","body":"<p dir=\"auto\">نص</p>","text":"نص","folderId":"f","pinned":true,"quick":true,"later":[1],"labels":["l"],"attachments":[{"id":"f1","name":"a/b.pdf","type":"file","mime":"application/pdf","size":3,"driveItemId":"x"}],"createdAt":"2026-12-23T10:00:00.000Z","updatedAt":"2026-12-24T10:00:00.000Z"},
        {"id":"b","title":"","body":"","text":"","attachments":[]}],
        "folders":[{"id":"f","name":"العمل","parentId":null,"cover":"sea"}],"labels":[{"id":"l","name":"مهم","color":"red"}]}"""

    @Test fun `a backup is opened with its files, kept after a restart, and saved again as it was`() {
        val home = folder.newFolder()
        val store = store(home)
        val file = zip("notati.json" to backup, "files/f1/a_b.pdf" to "pdf")
        assertEquals(Restored(2, 0, 0, 0), runBlocking { store.restoreBackup(file).await() })
        store.settle()
        assertEquals("pdf", store.fileOf(store.note("a")!!.attachments[0]).readText())

        val again = store(home)
        val note = again.note("a")!!
        assertEquals(store.notes.toSet(), again.notes.toSet())
        assertEquals(Json.parseToJsonElement("[1]"), note.extra["later"])
        assertEquals("sea", again.folders.single().toJson()["cover"]!!.jsonPrimitive.content)
        assertTrue(note.quick && note.pinned)

        val copy = File(folder.root, "copy.zip")
        assertEquals(0, again.saveBackup(copy.outputStream(), again.notes, again.folders, again.labels))
        val other = store()
        assertEquals(Restored(2, 0, 0, 0), runBlocking { other.restoreBackup(copy).await() })
        other.settle()
        assertEquals(again.notes.toSet(), other.notes.toSet())
        assertEquals("pdf", other.fileOf(note.attachments[0]).readText())
    }

    @Test fun `a backup never replaces a note that is here`() {
        val store = store()
        store.save(Note(id = "a", title = "أولى", body = "<p>أحدث</p>", text = "أحدث"))
        store.settle()
        assertEquals(Restored(1, 1, 0, 0), runBlocking { store.restoreBackup(zip("notati.json" to backup)).await() })
        store.settle()
        assertEquals("أحدث", store.note("a")!!.text)
        assertEquals(listOf("نص"), runBlocking { store.write { store.records.versions("a") }.await() }.map { it.text })
        assertEquals(Restored(0, 0, 2, 0), runBlocking { store.restoreBackup(zip("notati.json" to backup)).await() })
    }

    @Test fun `another file is not taken for a backup`() {
        val store = store()
        for (bad in listOf(folder.newFile().apply { writeText("hello") }, zip("x.txt" to "x"), zip("notati.json" to "{}"), zip("notati.json" to "not json")))
            assertThrows(NotABackup::class.java) { runBlocking { store.restoreBackup(bad).await() } }
        assertTrue(store.notes.isEmpty())
        assertFalse(store.failed)
    }

    @Test fun `a file name cannot leave its folder`() {
        val file = store(folder.root).fileOf(Attachment(buildJsonObject { put("id", "x"); put("name", "../../evil") }))
        assertTrue(file.canonicalPath.startsWith(File(folder.root, "files/x").canonicalPath))
    }

    @Test fun `what is in a deleted folder moves up`() {
        val store = store()
        store.saveFolders(listOf(Folder("top", "أ"), Folder("mid", "ب", "top"), Folder("low", "ج", "mid")))
        store.save(listOf(Note("1", folderId = "mid"), Note("2", folderId = "top")))
        val before = store.note("1")!!.updatedAt
        store.delete(store.folders.first { it.id == "mid" })
        assertEquals("top", store.folders.first { it.id == "low" }.parentId)
        assertEquals("top", store.note("1")!!.folderId)
        assertEquals(before, store.note("1")!!.updatedAt)
        store.delete(store.folders.first { it.id == "top" })
        assertNull(store.folders.single().parentId)
        assertTrue(store.notes.all { it.folderId == null })
    }

    @Test fun `folders keep the order they are put in, and a deleted label leaves its notes`() {
        val home = folder.newFolder()
        val store = store(home)
        store.saveFolders(listOf(Folder("a", "أ"), Folder("b", "ب"), Folder("c", "ج")))
        val (a, b, c) = flatten(store.folders).map { it.folder }
        store.arrange(listOf(c, a, b))
        store.save(Label("l", "وسم"))
        store.save(Note("1", labels = listOf("l", "m")))
        store.delete(store.labels.single())
        store.settle()
        val again = store(home)
        assertEquals("c a b", flatten(again.folders).joinToString(" ") { it.folder.id })
        assertEquals(listOf("m"), again.note("1")!!.labels)
        assertTrue(again.labels.isEmpty())
    }

    @Test fun `earlier texts are kept, but not every save`() {
        val store = store()
        fun versions() = runBlocking { store.write { store.records.versions("1") }.await() }.map { it.text }
        fun write(text: String) = store.save(store.note("1")!!.copy(body = text, text = text))
        val old = Instant.now().minus(Duration.ofHours(1)).toString()
        store.save(Note("1", body = "قديم", text = "قديم", createdAt = old), touch = false)
        write("قديم و"); write("قديم وج"); write("قديم وجديد يطول ثم يطول ثم يطول")
        assertEquals(listOf("قديم"), versions())
        write("مسح")
        assertEquals(setOf("قديم", "قديم وجديد يطول ثم يطول ثم يطول"), versions().toSet())
        store.save(store.note("1")!!.copy(pinned = true))
        assertEquals(2, versions().size)
        store.deleteForever(listOf(store.note("1")!!))
        assertTrue(versions().isEmpty())
    }

    @Test fun `old notes leave the trash, and the first note is made only once`() {
        val home = folder.newFolder()
        fun ago(days: Long) = Instant.now().minus(Duration.ofDays(days)).toString()
        val notes = listOf(Note("old", trashed = true, trashedAt = ago(31)), Note("new", trashed = true, trashedAt = ago(29)), Note("kept", createdAt = ago(90)))
        assertEquals(setOf("new", "kept"), store(home, notes).notes.map { it.id }.toSet())
        assertEquals(setOf("new", "kept"), store(home, listOf(Note("sample"))).notes.map { it.id }.toSet())
        assertEquals(listOf("sample"), store(first = listOf(Note("sample"))).notes.map { it.id })
    }
}
