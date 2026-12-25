package io.github.mabdulwahed.notati.sync

import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException

/** OneDrive in memory: every change has a number, and a link is the number it was given at. */
class FakeDrive : Drive {
    class Held(val path: String, val bytes: ByteArray, val eTag: String, val at: Int)
    val files = LinkedHashMap<String, Held>()
    private val gone = LinkedHashMap<String, Int>()
    private var count = 0
    private var ids = 0
    var expired = false
    var offline = false
    /** How long an answer takes. */
    var slow = 0L
    fun spoil(path: String, text: String) { put(path, text.toByteArray()) }
    var beforeWrite: (String) -> Unit = {}
    val calls = ArrayList<String>()

    private fun item(id: String, h: Held) = Item(id, h.path.substringAfterLast('/'), h.eTag)
    private fun check() { if (offline) throw IOException("offline") }
    private fun put(path: String, bytes: ByteArray): Item {
        val id = files.entries.find { it.value.path == path }?.key ?: "item${++ids}"
        files[id] = Held(path, bytes, "tag${++count}", count)
        return item(id, files.getValue(id))
    }
    override fun changes(link: String?): Pair<List<Item>, String> {
        check()
        if (link != null && expired) { expired = false; throw DriveError(410, "too old") }
        val from = link?.toInt() ?: 0
        return (files.filter { it.value.at > from }.map { item(it.key, it.value) } + (if (link == null) emptyList() else gone.filter { it.value > from }.map { Item(it.key, deleted = true) })) to "$count"
    }
    override fun read(id: String): JsonObject { check(); Thread.sleep(slow); return jsonOf((files[id] ?: throw DriveError(404, "")).bytes.decodeToString()) }
    override fun readAt(path: String) = files.entries.find { it.value.path == path }?.let { item(it.key, it.value) to read(it.key) }
    override fun write(path: String, json: JsonObject, eTag: String?): Item {
        check(); beforeWrite(path); calls += "write $path"
        val old = files.values.find { it.path == path }
        if (eTag != null && old?.eTag != eTag) throw DriveError(412, "changed")
        return put(path, json.toString().toByteArray()).also { if (lost) throw java.net.SocketTimeoutException("no answer") }
    }
    /** Whether what is written arrives, but its answer does not. */
    var lost = false
    /** What happens after the first piece of a file. */
    var afterPiece: () -> Unit = {}
    /** The answer for a file that is not taken. */
    var refuse: (String) -> Int? = { null }
    override fun upload(path: String, file: File, mime: String, session: Drive.Session, onProgress: (Float) -> Unit): Item { check(); refuse(path)?.let { calls += "refused $path"; throw DriveError(it, "no") }; onProgress(0f); afterPiece(); onProgress(.5f); folders[path.split('/')[1]] = java.time.Instant.now(); calls += "upload $path"; return put(path, file.readBytes()) }
    override fun download(id: String, to: File) { calls += "download $id"; Thread.sleep(slow); to.parentFile!!.mkdirs(); to.writeBytes((files[id] ?: throw DriveError(404, "")).bytes) }
    override fun sizeOf(id: String): Long? { check(); return files[id]?.bytes?.size?.toLong() }
    override var time: java.time.Instant? = null
    override fun duplicate(path: String, to: String) { check(); put(to, files.values.single { it.path == path }.bytes) }
    var beforeRemove: () -> Unit = {}
    override fun remove(id: String, eTag: String?) { check(); beforeRemove(); if (eTag != null && files[id].let { it != null && it.eTag != eTag }) throw DriveError(412, "changed"); if (id.startsWith("folder/")) { folders -= id.substringAfter('/'); return }; if (files.remove(id) != null) gone[id] = ++count }
    /** Folders that were made, with their time. A real drive keeps them when their files go. */
    val folders = LinkedHashMap<String, java.time.Instant>()
    override fun emptyFolders(path: String) = folders.filter { (name) -> files.values.none { it.path.startsWith("$path/$name/") } }.map { EmptyFolder("folder/${it.key}", it.key, it.value) }
    fun wipe() { files.keys.toList().forEach(::remove) }
}

@RunWith(RobolectricTestRunner::class)
class EngineTest {
    @get:Rule val folder = TemporaryFolder()
    private val drive = FakeDrive()

    private fun <T> wait(work: suspend CoroutineScope.() -> T): T {
        val job = CoroutineScope(Dispatchers.Main).async { work() }
        val until = System.currentTimeMillis() + 20_000
        while (!job.isCompleted) { shadowOf(Looper.getMainLooper()).idle(); check(System.currentTimeMillis() < until) { "too long" }; Thread.sleep(1) }
        @OptIn(ExperimentalCoroutinesApi::class) return job.getCompleted()
    }

    inner class Phone(name: String) {
        private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        private val main = android.os.Handler(Looper.getMainLooper())
        val store = Store(Room.inMemoryDatabaseBuilder(context, NotesDatabase::class.java).build(), folder.newFolder(name), name) { main.post(it) }
        val marks = Room.inMemoryDatabaseBuilder(context, MarksDatabase::class.java).build()
        val engine = Engine(store, marks, drive) { "$it (copy)" }
        init { store.load { listOf(Note(SAMPLE_ID, "sample", "<p>x</p>", "x", createdAt = "2026-01-01T00:00:00Z")) }; wait { store.written() }; shadowOf(Looper.getMainLooper()).idle() }
        fun sync(large: Boolean = true) = wait { engine.run({ large }).also { store.written() } }
        fun news() = wait { engine.hasNews() }
        fun titles() = store.notes.filter { it.id != SAMPLE_ID }.map { it.title }.sorted()
        fun write(id: String, text: String) { Thread.sleep(3); store.save((store.note(id) ?: Note(id)).copy(title = text, body = "<p>$text</p>", text = text)) }
        fun attach(id: String, name: String, size: Int = 10): Attachment {
            val file = File(folder.root, "new").apply { writeBytes(ByteArray(size) { 7 }) }
            val att = store.adopt(file, name, "application/pdf")
            store.save(store.note(id)!!.let { it.copy(attachments = it.attachments + att) })
            return att
        }
    }
    private val a = newKey()
    private val b = newKey()

    /** A phone whose notes are in a file, so that the app can be started again. */
    inner class Disk(private val home: File, val marks: MarksDatabase = Room.inMemoryDatabaseBuilder(context, MarksDatabase::class.java).build()) {
        val file = File(home, "notes.db")
        private val db = Room.databaseBuilder(context, NotesDatabase::class.java, file.path).build()
        val store = Store(db, home, home.name) { android.os.Handler(Looper.getMainLooper()).post(it) }
        val engine = Engine(store, marks, drive) { "$it (copy)" }
        init { store.load { emptyList() }; settle() }
        fun settle() = repeat(3) { runCatching { wait { store.written() } }; shadowOf(Looper.getMainLooper()).idle() }
        fun sync() { wait { engine.run({ true }) }; settle() }
        fun sql(text: String) = db.openHelper.writableDatabase.execSQL(text)
        fun put(id: String, text: String) { Thread.sleep(3); store.save((store.note(id) ?: Note(id)).copy(title = text, body = "<p>$text</p>", text = text)); settle() }
        fun titles() = store.notes.map { it.title }.sorted()
        fun again(): Disk { settle(); db.close(); return Disk(home, marks) }
        fun damaged(): Disk { settle(); db.close(); File(home, "notes.db-wal").delete(); File(home, "notes.db-shm").delete(); file.writeBytes(ByteArray(file.length().toInt()) { 0x5a }); return Disk(home, marks) }
    }
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private fun there(path: String = "notes/") = drive.files.values.count { it.path.startsWith(path) }

    @Test fun `a damaged database takes nothing from OneDrive, and all comes back from there`() {
        val one = Disk(folder.newFolder("one"))
        one.store.save(Folder("f", "Work")); one.store.save(Label("l", "Plan"))
        one.put(a, "first"); one.put(b, "second")
        one.store.save(one.store.note(a)!!.let { it.copy(folderId = "f", attachments = listOf(one.store.adopt(File(folder.root, "x").apply { writeText("x") }, "x.pdf", "application/pdf"))) })
        one.sync()
        val after = one.damaged()
        assertEquals(emptyList<String>(), after.titles())
        after.sync()
        assertEquals(listOf("first", "second"), after.titles())
        assertEquals("Work" to "Plan", after.store.folders.single().name to after.store.labels.single().name)
        assertEquals(2 to 1, there() to there("attachments/"))
        assertTrue(after.store.fileOf(after.store.note(a)!!.attachments.single()).exists())
        assertFalse(wait { after.engine.hasNews() })
        // Deleting works as before.
        after.store.deleteForever(listOf(after.store.note(a)!!)); after.store.delete(after.store.folders.single()); after.sync()
        assertEquals(1 to 0, there() to there("attachments/"))
        assertEquals(listOf("second"), after.again().titles())
        assertEquals(emptyList<Folder>(), after.store.folders)
        assertEquals("OneDrive has heard of it", emptySet<String>(), after.store.gone)
    }

    @Test fun `an old backup opened after the damage does not replace what is newer in OneDrive`() {
        val one = Disk(folder.newFolder("one"))
        one.put(a, "old")
        val zip = File(folder.root, "b.zip"); one.store.saveBackup(zip.outputStream(), one.store.notes, emptyList(), emptyList())
        one.put(a, "new"); one.put(b, "later"); one.sync()
        val after = one.damaged()
        wait { after.store.restoreBackup(zip).await() }; after.settle()
        assertEquals(listOf("old"), after.titles())
        after.sync(); after.sync()
        assertEquals("new", after.store.note(a)!!.title)
        assertEquals(listOf("later", "new", "old (copy)"), after.titles())
    }

    @Test fun `one note missing from the database comes back, and one deleted before a restart stays deleted`() {
        val one = Disk(folder.newFolder("one"))
        one.put(a, "first"); one.put(b, "second"); one.sync()
        one.sql("DELETE FROM notes WHERE id = '$a'")
        val two = one.again(); assertEquals(listOf("second"), two.titles())
        two.sync(); assertEquals(listOf("first", "second"), two.titles()); assertEquals(2, there())
        two.store.deleteForever(listOf(two.store.note(b)!!))
        val three = two.again(); assertTrue(wait { three.engine.hasNews() }); three.sync()
        assertEquals(listOf("first"), three.titles()); assertEquals(1, there())
    }

    @Test fun `a full phone takes nothing from OneDrive, and syncing goes on once there is room`() {
        val one = Disk(folder.newFolder("one"))
        one.put(a, "first"); one.put(b, "second"); one.sync()
        val two = Disk(folder.newFolder("two"))
        two.sql("CREATE TRIGGER full BEFORE INSERT ON notes BEGIN SELECT RAISE(ABORT, 'full'); END")
        assertTrue(runCatching { two.sync() }.isFailure)
        assertTrue("again", runCatching { two.sync() }.isFailure)
        val after = two.again(); assertEquals(emptyList<String>(), after.titles())
        assertTrue(runCatching { after.sync() }.isFailure)
        assertEquals(2, there())
        after.sql("DROP TRIGGER full"); after.sync()
        assertEquals(listOf("first", "second"), after.titles())
        // Written though it failed at first
        assertEquals(listOf("first", "second"), after.again().also { it.sync() }.titles()); assertEquals(2, there())
    }

    @Test fun `a file that OneDrive refuses holds back nothing else`() {
        val one = Phone("one")
        one.write(a, "with files"); val bad = one.attach(a, "bad.pdf"); one.attach(a, "good.pdf"); one.write(b, "plain")
        drive.refuse = { if ("bad" in it) 400 else null }
        assertEquals(listOf("bad.pdf"), one.sync().refused)
        assertEquals(2 to 1, there() to there("attachments/"))
        assertFalse(one.news())
        one.write(b, "changed"); assertEquals(listOf("bad.pdf"), one.sync().refused)
        assertEquals("not over and over", 1, drive.calls.count { it.startsWith("refused") })
        assertTrue(one.store.fileOf(bad).exists())
        // Taken out of the note, it is told of no more.
        one.store.save(one.store.note(a)!!.let { n -> n.copy(attachments = n.attachments.filter { it.id != bad.id }) })
        assertEquals(emptyList<String>(), one.sync().refused)
        // What is about all of them still stops the round.
        one.attach(b, "x.pdf"); drive.refuse = { 503 }
        assertTrue(runCatching { one.sync() }.isFailure)
        drive.refuse = { null }; one.sync(); assertEquals(2, there("attachments/"))
    }

    @Test fun `notes do not wait for a large file, and names that OneDrive does not take are changed`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "n"); one.attach(a, "big.pdf", 11 * 1024 * 1024)
        for (name in listOf("CON.pdf", "com1", "~\$x.docx", "a_vti_b", "CONTRACT.pdf")) one.attach(a, name)
        drive.refuse = { path -> if ("big" in path) { assertEquals(1, there()); 503 } else null }
        assertTrue(runCatching { one.sync() }.isFailure)
        two.sync(); assertEquals(listOf("n"), two.titles())
        drive.refuse = { null }; one.sync(); two.sync()
        assertEquals(setOf("big.pdf", "_CON.pdf", "_com1", "_~\$x.docx", "a_vti-b", "CONTRACT.pdf"), drive.files.values.filter { it.path.startsWith("attachments/") }.map { it.path.substringAfterLast('/') }.toSet())
        assertTrue("the other phone knows where it is", two.store.note(a)!!.attachments.all { it.driveItemId != null })
        assertEquals("their names in the note stay", "CON.pdf", two.store.note(a)!!.attachments[1].name)
        assertFalse(one.news()); assertFalse(two.news())
    }

    @Test fun `deleting for good spares a note that was brought back on another phone`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "first"); one.attach(a, "x.pdf"); one.store.save(one.store.note(a)!!.copy(trashed = true)); one.sync(); two.sync()
        two.store.save(two.store.note(a)!!.copy(trashed = false)); two.write(a, "written on"); two.sync()
        one.store.deleteForever(listOf(one.store.note(a)!!)); one.sync()
        assertEquals("written on", one.store.note(a)?.title); assertEquals(1 to 1, there() to there("attachments/"))
        // Changed there, but still in the trash
        one.store.save(one.store.note(a)!!.copy(trashed = true)); one.sync(); two.sync()
        two.store.save(two.store.note(a)!!.copy(pinned = true)); two.sync()
        one.store.deleteForever(listOf(one.store.note(a)!!)); one.sync(); two.sync()
        assertEquals(0 to 0, there() to there("attachments/")); assertNull(one.store.note(a)); assertNull(two.store.note(a))
    }

    @Test fun `so does one that is brought back there at the same moment`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "first"); one.attach(a, "x.pdf"); one.sync(); two.sync()
        one.store.deleteForever(listOf(one.store.note(a)!!))
        drive.beforeRemove = { drive.beforeRemove = {}; two.write(a, "changed"); drive.write("notes/$a.json", two.store.note(a)!!.toJson(), null) }
        assertTrue(one.sync().again); one.sync()
        assertEquals("changed", one.store.note(a)?.title); assertEquals(1 to 1, there() to there("attachments/"))
    }

    @Test fun `a note there that can't be read stops nothing`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "first"); one.write(b, "second"); one.sync(); two.sync()
        val other = newKey()
        for (text in listOf("", "<html>", "[]", "{}", "{\"id\"")) {
            drive.spoil("notes/$other.json", text)
            assertEquals(text, listOf("$other.json"), one.sync().broken)
        }
        one.write(a, "changed")
        assertEquals("it is still told of", listOf("$other.json"), one.sync().broken)
        assertEquals("", "{\"id\"", drive.files.values.single { other in it.path }.bytes.decodeToString())
        two.sync(); assertEquals(listOf("changed", "second"), two.titles())
        // It is a note again
        drive.spoil("notes/$other.json", Note(other, "back").toJson().toString())
        assertEquals(emptyList<String>(), one.sync().broken)
        assertEquals(listOf("back", "changed", "second"), one.titles())
        drive.spoil("notes/$other.json", "x"); drive.remove(drive.files.entries.single { other in it.value.path }.key)
        assertEquals(emptyList<String>(), one.sync().broken)
    }

    @Test fun `what can't be read there is written again from the phone that has it`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "first"); one.store.save(Folder("f", "folder")); one.sync(); two.sync()
        drive.spoil("notes/$a.json", "{"); drive.spoil("folders.json", "")
        assertEquals(emptyList<String>(), one.sync().broken)
        assertEquals("first", jsonOf(drive.files.values.single { a in it.path }.bytes.decodeToString()).text("title"))
        two.sync(); assertEquals(listOf("first"), two.titles()); assertEquals(listOf("folder"), two.store.folders.map { it.name })
        // Broken between reading and writing
        one.write(a, "second"); drive.beforeWrite = { drive.beforeWrite = {}; drive.spoil(it, "{") }
        assertTrue(one.sync().again); one.sync(); two.sync()
        assertEquals(listOf("second"), two.titles())
    }

    @Test fun `a new phone reads several notes at a time`() {
        val one = Phone("one")
        one.store.save(List(60) { Note(newKey(), "note $it") }); one.sync()
        val two = Phone("two"); drive.slow = 50
        val start = System.currentTimeMillis(); two.sync()
        val took = System.currentTimeMillis() - start
        assertEquals(one.titles(), two.titles())
        assertTrue("$took ms", took < 60 * 50 / 2)
        println("60 notes of 50 ms in $took ms")
    }

    @Test fun `the empty folder of a deleted note goes, and that of another phone's upload stays`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "first"); one.attach(a, "a.pdf"); one.write(b, "second"); one.attach(b, "b.pdf")
        val long = java.time.Instant.now().minusSeconds(2 * 24 * 60 * 60)
        drive.folders["left"] = long; drive.folders["uploading"] = java.time.Instant.now()
        one.sync(); two.sync()
        assertEquals("one that was left goes in time", setOf(a, b, "uploading"), drive.folders.keys)
        one.store.deleteForever(listOf(one.store.note(a)!!)); one.sync()
        assertEquals(setOf(b, "uploading"), drive.folders.keys)
        assertEquals(1, drive.files.values.count { it.path.startsWith("attachments/") })
    }

    @Test fun `files leave the phone only when OneDrive has all of them, and come back when wanted`() {
        val one = Phone("one")
        one.write(a, "files")
        val (small, large, cut, new) = listOf(one.attach(a, "small.pdf"), one.attach(a, "large.pdf", 5000), one.attach(a, "cut.pdf", 5000), one.attach(a, "new.pdf", 5000))
        fun now(att: Attachment) = one.store.note(a)!!.attachments.first { it.id == att.id }
        fun here(att: Attachment) = one.store.fileOf(att).exists()
        val month = 30L * 24 * 60 * 60 * 1000
        val at = System.currentTimeMillis() - month
        assertEquals("not sent yet", 0L, wait { one.engine.free(one.engine.removable(one.store.notes)) })
        one.sync()
        for (att in listOf(small, large, cut)) one.store.fileOf(att).setLastModified(at - 1000)
        val id = now(cut).driveItemId!!
        drive.files[id] = drive.files.getValue(id).let { FakeDrive.Held(it.path, it.bytes.copyOf(100), it.eTag, it.at) }
        assertEquals(5000L, wait { one.engine.freeOld(1000, at) })
        assertEquals(listOf(true, false, true, true), listOf(small, large, cut, new).map(::here))
        one.sync()
        assertFalse("syncing does not bring it back", here(large))
        assertFalse(one.news())
        assertEquals("nothing is gone from OneDrive", 4, drive.files.values.count { it.path.startsWith("attachments/") })
        wait { one.engine.fetch(now(large)) }
        assertTrue(here(large)); assertEquals(5000L, one.store.fileOf(large).length()); assertFalse(one.store.isFreed(large))

        drive.offline = true
        assertThrows(IOException::class.java) { wait { one.engine.free(one.engine.removable(one.store.notes)) } }
        assertTrue(here(small))
        drive.offline = false
        assertEquals(10010L, wait { one.engine.free(one.engine.removable(one.store.notes)) })
        assertEquals(listOf(false, false, true, false), listOf(small, large, cut, new).map(::here))
    }

    @Test fun `notes, folders and labels reach another phone, and edits and deletions follow`() {
        val one = Phone("one"); val two = Phone("two")
        one.store.save(Folder("f", "Work")); one.store.save(Label("l", "Plan"))
        one.write(a, "first"); one.write(b, "second")
        assertTrue(one.news()); one.sync(); assertFalse(one.news())
        assertEquals("the sample stays here", 2, drive.files.values.count { it.path.startsWith("notes/") })
        two.sync(); assertFalse(two.news())
        assertEquals(listOf("first", "second"), two.titles())
        assertEquals("Work" to "Plan", two.store.folders.single().name to two.store.labels.single().name)

        two.write(a, "first changed")
        two.store.save(two.store.note(b)!!.copy(trashed = true)); two.store.save(two.store.folders.single().copy(name = "Office")); two.store.delete(two.store.labels.single())
        assertTrue(two.news()); two.sync(); one.sync()
        assertEquals("first changed", one.store.note(a)!!.title)
        assertTrue(one.store.note(b)!!.trashed)
        assertEquals("Office", one.store.folders.single().name)
        assertTrue(one.store.labels.isEmpty())
        two.sync(); assertTrue("it does not come back", two.store.labels.isEmpty())

        two.store.deleteForever(listOf(two.store.note(b)!!)); two.sync(); one.sync()
        assertNull(one.store.note(b))
        drive.calls.clear(); one.sync(); two.sync()
        assertEquals("nothing left to say", emptyList<String>(), drive.calls)
    }

    @Test fun `a note changed on both sides is kept twice`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "start"); one.sync(); two.sync()
        one.write(a, "older"); two.write(a, "newer")
        two.sync(); one.sync(); two.sync(); one.sync()
        for (phone in listOf(one, two)) { assertEquals(listOf("newer", "older (copy)"), phone.titles()); assertEquals("newer", phone.store.note(a)!!.title) }
        // The other way round: the newer one is here.
        one.write(a, "old2"); two.write(a, "new2")
        one.sync(); two.sync(); one.sync()
        assertEquals(listOf("new2", "old2 (copy)", "older (copy)"), one.titles())
        // Only moved to a folder on one side and pinned on the other: no copy
        one.store.save(one.store.note(a)!!.copy(folderId = "x")); Thread.sleep(3); two.store.save(two.store.note(a)!!.copy(pinned = true))
        one.sync(); two.sync(); one.sync()
        assertEquals(3, one.titles().size); assertTrue(one.store.note(a)!!.pinned)
    }

    @Test fun `a change made between reading and writing is not written over`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "start"); one.sync(); two.sync()
        one.write(a, "from one"); two.write(a, "from two")
        var first = true
        drive.beforeWrite = { if (first && it.startsWith("notes/")) { first = false; val j = two.store.note(a)!!; drive.write("notes/$a.json", j.toJson(), null) } }
        assertTrue(one.sync().again)
        one.sync(); one.sync()
        assertEquals(listOf("from one (copy)", "from two"), one.titles())
    }

    @Test fun `files go before their notes, wait for Wi-Fi when large, and come to another phone`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "n")
        val small = one.attach(a, "تقرير.pdf"); val twin = one.attach(a, "تقرير.pdf"); val big = one.attach(a, "big.pdf", 11 * 1024 * 1024)
        assertEquals(1, one.sync(large = false).waiting)
        assertEquals(listOf("upload attachments/$a/تقرير.pdf", "upload attachments/$a/تقرير (2).pdf", "write notes/$a.json"), drive.calls)
        assertEquals(0, one.sync().waiting)
        two.sync()
        assertTrue(two.store.fileOf(small).exists() && two.store.fileOf(twin).exists())
        assertFalse("read when it is opened", two.store.fileOf(big).exists())
        wait { two.engine.fetch(two.store.note(a)!!.attachments.last()) }
        assertEquals(11L * 1024 * 1024, two.store.fileOf(big).length())
        // Taken out there: its file goes from OneDrive and from the other phone.
        two.store.save(two.store.note(a)!!.let { n -> n.copy(attachments = n.attachments.filter { it.id != small.id }) }); two.sync()
        assertEquals(2, drive.files.values.count { it.path.startsWith("attachments/") })
        one.sync(); wait { one.store.written() }
        assertFalse(one.store.fileOf(small).exists()); assertTrue(one.store.fileOf(twin).exists())
    }

    @Test fun `deleting the folder in OneDrive empties no phone`() {
        val one = Phone("one")
        one.store.save(Folder("f", "Work")); one.write(a, "keep"); one.attach(a, "x.pdf"); one.sync()
        drive.wipe(); one.sync(); one.sync()
        assertEquals(listOf("keep"), one.titles()); assertEquals(1, one.store.folders.size)
        assertEquals(setOf("notes/$a.json", "folders.json", "attachments/$a/x.pdf"), drive.files.values.map { it.path }.toSet())
        // The same when the link has expired and the folder is another one
        drive.wipe(); drive.expired = true; one.sync(); one.sync()
        assertEquals(3, drive.files.size); assertEquals(listOf("keep"), one.titles())
    }

    @Test fun `edits of different fields on two phones are all kept`() {
        val one = Phone("one"); val two = Phone("two")
        fun edit(phone: Phone, change: (Note) -> Note) { Thread.sleep(3); phone.store.save(change(phone.store.note(a)!!)) }
        fun meet() { one.sync(); two.sync(); one.sync(); two.sync() }
        one.write(a, "start"); edit(one) { it.copy(labels = listOf("x", "y")) }; one.sync(); two.sync()
        edit(one) { it.copy(color = "red", labels = listOf("y", "one")) }
        edit(two) { it.copy(folderId = "f", labels = listOf("x", "y", "two")) }
        meet()
        for (phone in listOf(one, two)) phone.store.note(a)!!.let { assertEquals("red" to "f", it.color to it.folderId); assertEquals(setOf("y", "one", "two"), it.labels.toSet()) }
        // One writes and the other chooses a colour, which makes no copy.
        one.write(a, "written"); edit(two) { it.copy(color = "blue") }
        meet()
        for (phone in listOf(one, two)) { assertEquals(listOf("written"), phone.titles()); assertEquals("blue", phone.store.note(a)!!.color) }
        // On both sides the newer one wins.
        edit(one) { it.copy(color = "green") }; edit(two) { it.copy(color = "pink") }
        meet()
        assertEquals("pink" to "pink", one.store.note(a)!!.color to two.store.note(a)!!.color)
        // What was written in a note that the other threw away is not thrown away with it.
        one.write(a, "more"); edit(two) { it.copy(trashed = true, trashedAt = now()) }
        meet()
        assertTrue(one.store.notes.any { it.title.startsWith("more") && !it.trashed })
        assertFalse(one.news()); assertFalse(two.news())
    }

    @Test fun `a list of folders that can't be read is kept before it is written anew`() {
        val one = Phone("one")
        one.store.save(Folder("f", "Work")); one.sync()
        drive.spoil("folders.json", "{\"items\": [cut"); one.sync()
        val kept = drive.files.values.single { it.path.startsWith("folders-") }
        assertEquals("{\"items\": [cut", kept.bytes.decodeToString())
        assertTrue("Work" in drive.files.values.single { it.path == "folders.json" }.bytes.decodeToString())
        one.sync(); assertEquals("once", 1, drive.files.values.count { it.path.startsWith("folders-") })
    }

    @Test fun `the trash is emptied by the time of OneDrive`() {
        val one = Phone("one")
        val today = java.time.Instant.now()
        one.write(a, "n"); one.store.save(one.store.note(a)!!.copy(trashed = true, trashedAt = today.toString()))
        one.sync(); assertNotNull(one.store.note(a))
        drive.time = today.plus(java.time.Duration.ofDays(29)); one.sync(); assertNotNull(one.store.note(a))
        drive.time = today.plus(java.time.Duration.ofDays(31)); one.sync(); assertNull(one.store.note(a))
        one.sync(); assertEquals(0, there())
    }

    @Test fun `a note whose answer was lost is not kept twice`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "start"); one.sync(); two.sync()
        fun lose() { drive.lost = true; assertTrue(runCatching { one.sync() }.isFailure); drive.lost = false }
        one.write(a, "sent"); lose()
        one.write(a, "written on"); one.sync(); one.sync(); two.sync()
        for (phone in listOf(one, two)) assertEquals(listOf("written on"), phone.titles())
        // A new note, and one that is deleted before the next round
        one.write(b, "new"); lose(); one.write(b, "new and more"); one.sync()
        assertEquals(listOf("new and more", "written on"), one.titles())
        val c = newKey()
        one.write(c, "short"); lose(); one.store.deleteForever(listOf(one.store.note(c)!!)); one.sync(); one.sync()
        assertEquals(listOf("new and more", "written on"), one.titles()); assertEquals(2, there())
        // What another phone wrote is still kept beside it.
        two.sync(); one.write(a, "from one"); lose(); two.sync(); two.write(a, "from two"); two.sync(); one.write(a, "from one again")
        one.sync()
        assertEquals(listOf("from one again", "from two (copy)", "new and more"), one.titles())
    }

    @Test fun `a large file stops when Wi-Fi goes, or when syncing is given up`() {
        val one = Phone("one")
        one.write(a, "n"); val big = one.attach(a, "big.pdf", 11 * 1024 * 1024)
        var wifi = true
        drive.afterPiece = { wifi = false }
        assertEquals(1, wait { one.engine.run({ wifi }).also { one.store.written() } }.waiting)
        assertEquals("only the note went", 0 to 1, there("attachments/") to there())
        wifi = true
        lateinit var work: Job
        drive.afterPiece = { work.cancel() }
        wait { work = launch { one.engine.run({ true }) }; work.join() }
        assertTrue(work.isCancelled); assertEquals(0, there("attachments/"))
        drive.afterPiece = {}
        assertEquals(0, one.sync().waiting)
        assertTrue(one.store.note(a)!!.attachments.single { it.id == big.id }.uploaded)
    }

    @Test fun `a file that two want is brought once, and both hear how it went`() {
        val one = Phone("one"); val two = Phone("two")
        one.write(a, "n"); one.attach(a, "big.pdf", 11 * 1024 * 1024); one.sync(); two.sync()
        val att = two.store.note(a)!!.attachments.single()
        fun both() = wait { List(2) { async { runCatching { two.engine.fetch(att) }.isSuccess } }.awaitAll() }
        fun downloads() = drive.calls.count { it.startsWith("download") }
        drive.slow = 100; drive.calls.clear()
        val held = drive.files.remove(att.driveItemId!!)!!
        assertEquals(listOf(false, false), both()); assertEquals(1, downloads())
        drive.files[att.driveItemId!!] = held
        assertEquals(listOf(true, true), both()); assertEquals(2, downloads())
        assertEquals(11L * 1024 * 1024, two.store.fileOf(att).length())
    }

    @Test fun `what fails is done the next time, and another account gets everything`() {
        val one = Phone("one")
        one.write(a, "n"); one.attach(a, "x.pdf")
        drive.offline = true
        assertTrue(runCatching { one.sync() }.isFailure)
        assertTrue(one.news())
        drive.offline = false; one.sync(); assertFalse(one.news())
        drive.files.clear()
        wait { one.engine.forget() }
        assertTrue(one.news()); one.sync()
        assertEquals(setOf("notes/$a.json", "attachments/$a/x.pdf"), drive.files.values.map { it.path }.toSet())
    }
}
