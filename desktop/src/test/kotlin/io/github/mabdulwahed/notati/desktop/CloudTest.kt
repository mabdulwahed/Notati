package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.sync.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** The window with OneDrive, in which the phone has put its notes. */
class CloudTest : WindowTest() {
    private val drive = FakeDrive()
    private val account = MemoryKept("refresh" to "r", "access" to "a", "until" to "${Long.MAX_VALUE}", "id" to "me", "email" to "someone@example.com")
    private val opened = ArrayList<File>()
    private lateinit var marks: MarksFile
    private val sync get() = desk.sync!!
    private val png = File("src/main/resources/notati.png")

    private fun begin(notes: List<Note> = emptyList(), kept: Kept = account, prefs: (Prefs) -> Unit = {}) {
        marks = MarksFile(File(folder.root, "marks.db"))
        val words = MemoryKept()
        syncer = { store -> Syncer(Account(kept), store, words, object : Network { override val online get() = !drive.offline; override val metered = false }, CoroutineScope(here), { false }, { null }, isFull = { false }) {
            Engine(store, marks, drive, { desk.saveNote(it) }, conflictName = { "$it (نسخة متعارضة)" })
        } }
        start(notes, prefs = prefs)
        desk.picker = Picker(files = { listOf(png) }, saveAs = { File(folder.root, "saved-$it") }, open = { opened += it })
    }
    private fun round() { settle(); sync.sync(); settle(); until("a round of syncing: ${sync.state} ${sync.reason}") { sync.state == SyncState.SYNCED } }

    private fun attachment(id: String, name: String, mime: String, type: String, bytes: ByteArray, drawing: Boolean = false): Attachment {
        drive.spoil("attachments/x/$name", String(bytes, Charsets.ISO_8859_1))
        val item = drive.files.entries.last().let { (key, held) -> drive.files[key] = FakeDrive.Held(held.path, bytes, held.eTag, held.at); key }
        return Attachment(buildJsonObject { put("id", id); put("name", name); put("type", type); put("mime", mime); put("size", bytes.size); put("driveItemId", item); put("uploaded", true); if (drawing) put("drawing", true) })
    }
    private fun there(note: Note) = drive.spoil("notes/${note.id}.json", note.toJson().toString())
    private fun onDrive(id: String) = Note.of(Json.parseToJsonElement(drive.files.values.single { it.path == "notes/$id.json" }.bytes.decodeToString()).jsonObject)
    private fun p(text: String) = "<p>$text</p>"

    private val trip = newKey()
    private val table = "<table><tbody><tr><th><p>المدينة</p></th><th><p>الأيام</p></th></tr><tr><td><p>أبها</p></td><td><p>3</p></td></tr></tbody></table>"
    private fun phone() {
        val drawing = attachment("draw1", "رسم.png", "image/png", "image", png.readBytes(), drawing = true)
        val sound = attachment("sound1", "تسجيل.m4a", "audio/mp4", "file", ByteArray(4000) { 1 })
        val pdf = attachment("pdf1", "عقد الإيجار.pdf", "application/pdf", "file", ByteArray(300_000) { 2 })
        there(Note(trip, title = "رحلة أبها", body = p("نبدأ من هنا") + table + "<div data-attachment=\"draw1\"></div>" + p("آخر سطر"), text = "نبدأ من هنا", attachments = listOf(drawing, sound, pdf), extra = JsonObject(mapOf("later" to JsonPrimitive("x")))))
        there(Note(title = "من الهاتف", body = p("سطر واحد"), text = "سطر واحد", updatedAt = "2026-01-02T10:00:00Z"))
    }

    @Test fun `the notes of the phone with their pictures and files`() {
        phone(); begin(listOf(sampleNote("جرّب", "pc")))
        round()
        assertTrue(store.notes.map { it.title }.containsAll(listOf("رحلة أبها", "من الهاتف", "جرّب")))
        assertTrue("the first note of the app is not sent", drive.files.values.none { SAMPLE_ID in it.path })
        desk.show(trip); settle()
        until("the picture") { store.fileOf(store.note(trip)!!.attachments[0]).exists() }
        picture("sync-note"); assertTrue(isThere("عقد الإيجار.pdf")); assertTrue(isThere("تمت المزامنة"))
        // What this version can't change yet is as it was after the text around it was written in.
        val e = desk.open!!.editing; e.select(0); e.type("اليوم "); desk.saveOpen(); round()
        val sent = onDrive(trip)
        assertTrue(sent.body, "اليوم نبدأ" in sent.body && "أبها</p></td>" in sent.body && "draw1" in sent.body)
        assertEquals(listOf("draw1", "sound1", "pdf1"), sent.attachments.map { it.id }); assertTrue(sent.attachments[0].isDrawing); assertEquals("x", sent.extra["later"]!!.jsonPrimitive.content)
        // Opened by what Windows has for it, as a copy
        press("عقد الإيجار.pdf"); until("a file that opens") { opened.isNotEmpty() }
        assertEquals("عقد الإيجار.pdf", opened[0].name); assertEquals(300_000, opened[0].length()); assertNotEquals(store.fileOf(sent.attachments[2]), opened[0])
        press("الإعدادات"); picture("sync-account"); assertTrue(nodes().isNotEmpty())
        press("المرفقات والتخزين"); until("sizes") { true }; picture("sync-storage")
    }

    @Test fun `the first note of the app gives way to the one of the phone`() {
        there(sampleNote("جرّب", "phone").copy(title = "ملاحظتي", updatedAt = "2025-01-01T00:00:00Z")); begin(listOf(sampleNote("جرّب", "pc"))); round()
        assertEquals(listOf("ملاحظتي"), store.notes.map { it.title }); assertEquals("ملاحظتي", desk.open!!.title.text)
    }

    @Test fun `an open note that is written in on the phone`() {
        phone(); begin(); round(); desk.show(trip); settle()
        val e = desk.open!!.editing
        e.select(e.doc.text.length)
        val end = e.doc.text.length
        there(onDrive(trip).let { it.copy(title = "رحلة أبها والباحة", body = p("سطر جديد") + it.body, updatedAt = "2027-01-01T00:00:00Z") }); round()
        assertTrue(e.doc.text.startsWith("سطر جديد\nنبدأ")); assertEquals("the cursor stays with its words", e.doc.text.length, e.start); assertTrue(e.doc.text.length > end); assertEquals("رحلة أبها والباحة", desk.open!!.title.text)
        // Written in here as well: neither is lost
        e.type(" كتب هنا")
        there(onDrive(trip).let { it.copy(body = p("كتب هناك") + it.body, updatedAt = "2028-01-01T00:00:00Z") }); round(); round()
        val texts = store.notes.map { it.body }
        assertTrue(texts.any { "كتب هنا" in it }); assertTrue(texts.any { "كتب هناك" in it }); assertTrue(find("متعارضة").body.contains("كتب هنا"))
        // Deleted there for good
        there(onDrive(trip).copy(trashed = true, trashedAt = "2028-01-02T00:00:00Z", updatedAt = "2028-01-02T00:00:00Z")); round(); assertTrue(desk.open!!.id != trip || desk.open!!.editing.readOnly)
        drive.remove(drive.files.entries.single { it.value.path == "notes/$trip.json" }.key); round()
        assertNull(store.note(trip)); assertNotEquals(trip, desk.open?.id); desk.saveOpen(); assertNull(store.note(trip))
    }

    @Test fun `files are added, changed in another program and taken out`() {
        begin(); key(Key.N, ctrl = true); type("خطة"); key(Key.Enter); type("نص")
        val id = desk.open!!.id
        val doc = File(folder.root, "ميزانية.xlsx").apply { writeText("one") }
        clip.files = listOf(doc, png, folder.root); key(Key.V, ctrl = true)
        until("the files") { store.note(id)?.attachments?.size == 2 }
        val file = store.note(id)!!.attachments.single { !it.isPicture }
        assertEquals("ميزانية.xlsx", file.name); assertEquals(1, desk.open!!.editing.doc.lines.count { it.attachment != null }); round()
        assertTrue(drive.files.values.any { it.path.endsWith("ميزانية.xlsx") && it.bytes.decodeToString() == "one" })
        picture("files")
        press("ميزانية.xlsx"); until("it opens") { opened.isNotEmpty() }
        opened[0].writeText("another"); opened[0].setLastModified(System.currentTimeMillis() + 5000)
        CoroutineScope(here).launch { desk.lent.look(desk, now = true) }
        until("the change") { store.note(id)!!.attachments.single { !it.isPicture }.id != file.id }
        val new = store.note(id)!!.attachments.single { !it.isPicture }
        assertEquals("another", store.fileOf(new).readText()); assertEquals("ميزانية.xlsx", new.name); round()
        assertEquals(listOf("another"), drive.files.values.filter { it.path.endsWith("ميزانية.xlsx") }.map { it.bytes.decodeToString() })
        rightClick("ميزانية.xlsx"); picture("file-menu"); press("حفظ باسم…"); until("a saved file") { File(folder.root, "saved-ميزانية.xlsx").exists() }
        rightClick("ميزانية.xlsx"); press("حذف من الملاحظة"); press("حذف"); assertEquals(1, store.note(id)!!.attachments.size); round()
        assertTrue(drive.files.values.none { it.path.endsWith("xlsx") })
        // Writing on does not bring it back, and the picture stays.
        type("م"); desk.saveOpen(); assertEquals(1, store.note(id)!!.attachments.size)
    }

    @Test fun `a file that was changed while Notati was closed`() {
        begin(); key(Key.N, ctrl = true); type("خطة"); val id = desk.open!!.id
        clip.files = listOf(File(folder.root, "a.txt").apply { writeText("one") }); desk.open!!.paste(false); until("the file") { store.note(id)?.attachments?.size == 1 }
        press("a.txt"); until("it opens") { opened.isNotEmpty() }
        saved(); close(); marks.close(); opened[0].writeText("later on")
        begin(); val job = CoroutineScope(here).launch { desk.lent.watch(desk) }
        until("the change") { store.fileOf(store.note(id)!!.attachments[0]).readText() == "later on" }; job.cancel()
    }

    @Test fun `signed out, without a connection, and with another account`() {
        val none = MemoryKept(); begin(kept = none)
        press("المزامنة متوقفة"); assertEquals(Part.ACCOUNT, desk.section); picture("sync-signed-out"); close(); marks.close()
        begin(); drive.offline = true; sync.sync(); until("no connection") { sync.state == SyncState.OFFLINE }; drive.offline = false; sync.connected(); until("the connection") { sync.state == SyncState.SYNCED }
        press("الإعدادات"); press("تسجيل الخروج"); picture("sync-sign-out"); key(Key.Enter); assertEquals(SyncState.SIGNED_OUT, sync.state)
    }

    @Test fun `what is kept in files is there again`() {
        val file = File(folder.root, "account")
        val turned = { b: ByteArray -> b.reversedArray() }
        KeptFile(file, turned, turned).put("a" to "سر", "b" to "2"); assertFalse("سر" in file.readText())
        KeptFile(file, turned, turned).let { assertEquals("سر", it["a"]); it.put("b" to null); assertNull(it["b"]) }
        assertNull(KeptFile(file, turned) { error("another computer") }["a"])
        val at = File(folder.root, "m.db")
        MarksFile(at).apply { put(NoteMark("n", "i", "t", "h")); put(listOf(FileMark("f", "g"))); putAll(listOf(Meta("base.n", "x"), Meta("link", "l"))); close() }
        MarksFile(at).apply { assertEquals(NoteMark("n", "i", "t", "h"), note("n")); assertEquals(listOf("base.n"), bases()); assertEquals(listOf(FileMark("f", "g")), files()); forget(); assertTrue(notes().isEmpty() && files().isEmpty() && meta("link") == null); close() }
    }

    private fun isThere(name: String) = runCatching { named(name) }.isSuccess
    private fun find(title: String) = store.notes.first { title in it.title }
    private fun rightClick(name: String) { click(named(name).boundsInRoot.center, button = PointerButton.Secondary); settle() }
}
