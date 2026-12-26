package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Tables, links between notes, cards of links, earlier versions, backups and PDFs. */
class LinkedTest : WindowTest() {
    private fun note(id: String, title: String, body: String, folderId: String? = null, more: (Note) -> Note = { it }) = parseHtml(body).write().let { more(Note(id, title = title, body = it.html, text = it.text, folderId = folderId, deviceId = "t", createdAt = "2026-12-20T08:00:00.000Z", updatedAt = "2026-12-20T08:0${id.length % 10}:00.000Z")) }
    private fun p(s: String) = "<p dir=\"auto\">$s</p>"
    private fun to(id: String, name: String) = "<a href=\"notati://note/$id\">$name</a>"
    private val editing get() = desk.open!!.editing
    private val table get() = editing.doc.tables.single()

    private fun tableOf(rows: List<List<String>>) = "<table><tbody>" + rows.mapIndexed { r, row -> "<tr>" + row.joinToString("") { if (r == 0) "<th>$it</th>" else "<td>$it</td>" } + "</tr>" }.joinToString("") + "</tbody></table>"

    @Test fun `a table is written in with keys`() {
        start(listOf(note("a", "ميزانية", p("قبل الجدول") + tableOf(listOf(listOf("البند", "المبلغ"), listOf("إيجار", "500"), listOf("Internet", "30"))) + p("بعده"))))
        desk.keysTo(Zone.TEXT); settle(); picture("40-table")
        editing.select(0); settle(); key(Key.DirectionDown)
        assertEquals(0 to 0, editing.cells.open!!.let { it.row to it.column })
        key(Key.Tab); key(Key.Tab); type(" الشقة"); assertEquals("إيجار الشقة", table.rows[1][0]); picture("41-cell")
        key(Key.Z, ctrl = true); assertEquals("إيجار", table.rows[1][0]); assertNotNull(editing.cells.open)
        key(Key.Y, ctrl = true); assertEquals("إيجار الشقة", table.rows[1][0])
        key(Key.Tab); key(Key.Tab); key(Key.Tab); key(Key.Tab); assertEquals(4, table.rows.size); type("ماء"); assertEquals("ماء", table.rows[3][0])
        key(Key.Enter); assertEquals(5, table.rows.size); type("كهرباء")
        key(Key.Enter, shift = true); type("وغاز"); assertEquals("كهرباء\nوغاز", table.rows[4][0]); picture("42-rows")
        press("إضافة عمود بعده"); assertEquals(3, table.columns); press("حذف هذا الصف"); assertEquals(4, table.rows.size)
        // Out of it, and back to the text
        key(Key.Escape); assertNull(editing.cells.open); key(Key.DirectionDown); type("س"); assertTrue(editing.doc.text, "س" in editing.doc.text.substringAfter(ATOM))
        desk.saveOpen(); assertTrue("كهرباء" !in store.note("a")!!.body && "ماء" in store.note("a")!!.text)
    }

    @Test fun `a cell is opened by a click, and the title takes the keys from it`() {
        start(listOf(note("a", "ميزانية", tableOf(listOf(listOf("البند", "المبلغ"), listOf("إيجار", "500"))) + p("بعده"))))
        val body = named("نص الملاحظة").boundsInRoot
        val margin = marginOf(body.width.toInt(), androidx.compose.ui.unit.Density(1f))
        val at = Offset(body.left + margin + 30, body.top + 6 + 60)
        click(at); assertEquals(1 to 1, editing.cells.open!!.let { it.row to it.column }); type("0"); assertTrue(table.rows[1][1], "0" in table.rows[1][1].drop(3) || table.rows[1][1].length == 4)
        pause(); click(at, button = PointerButton.Secondary); picture("43-cell-menu"); press("حذف هذا العمود"); assertEquals(1, table.columns)
        clip.text = "نص ملصوق"; pause(); key(Key.A, ctrl = true); key(Key.V, ctrl = true); assertEquals("نص ملصوق", table.rows[1][0])
        key(Key.A, ctrl = true); key(Key.X, ctrl = true); assertEquals("" to "نص ملصوق", table.rows[1][0] to clip.text)
        desk.keysTo(Zone.TITLE); settle(); assertNull(editing.cells.open); type("!"); assertTrue(desk.open!!.title.text.endsWith("!")); assertEquals("", table.rows[1][0])
        press("إدراج"); press("جدول"); assertEquals(2, editing.doc.tables.size); assertNotNull(editing.cells.open); type("جديد"); assertTrue("جديد" in editing.doc.words)
        press("حذف الجدول"); assertEquals(1, editing.doc.tables.size); type("هنا"); assertTrue("هنا" in editing.doc.text)
    }

    @Test fun `a wide table moves sideways`() {
        start(listOf(note("a", "واسع", tableOf(List(3) { r -> List(9) { "خلية طويلة $r $it مع كلام" } }))))
        val body = named("نص الملاحظة").boundsInRoot
        picture("44-wide")
        editing.cells.open(Cell(table.id, 1, 8)); settle(); picture("45-wide-end"); type("نهاية"); assertTrue(table.rows[1][8].endsWith("نهاية"))
        scene!!.sendPointerEvent(PointerEventType.Scroll, Offset(body.center.x, body.top + 30), Offset(20f, 0f), timeMillis = time); settle(); picture("46-wide-back")
    }

    @Test fun `notes link to each other`() {
        start(listOf(note("a", "اجتماع المشروع", p("الموعد يوم الأحد")), note("bb", "خطة السفر", p("راجع") + p(to("a", "اسم قديم")) + p("ثم " + to("a", "اسم قديم") + " مرة أخرى")), note("ccc", "ثالثة", p("نص عن الميزانية"))))
        desk.show("bb"); settle(); picture("50-note-card")
        assertEquals("راجع\nاجتماع المشروع\nثم اجتماع المشروع مرة أخرى", editing.doc.text)
        assertTrue("اسم قديم" in store.note("bb")!!.body) // the name alone is no edit
        val body = named("نص الملاحظة").boundsInRoot
        click(Offset(body.right - 90, body.top + 70)); assertEquals("a", desk.shown); picture("51-mentions")
        press("خطة السفر"); assertEquals("bb", desk.shown)
        desk.keysTo(Zone.TEXT); editing.select(editing.doc.text.length); settle(); press("إدراج"); press("ربط بملاحظة"); type("ميزانيه"); picture("52-pick"); key(Key.Enter)
        assertTrue(editing.doc.text, editing.doc.text.trim().endsWith("أخرى ثالثة")); assertEquals("ccc", editing.doc.noteLinks.last().noteId)
        // Another name, the trash, and gone
        store.save(store.note("a")!!.copy(title = "اجتماع مؤجل")); settle(); assertTrue(editing.doc.text, "ثم اجتماع مؤجل مرة" in editing.doc.text)
        desk.keysTo(Zone.LIST); desk.trash(listOf(store.note("a")!!)); settle(); picture("53-trashed"); pause()
        click(Offset(named("نص الملاحظة").boundsInRoot.right - 90, named("نص الملاحظة").boundsInRoot.top + 70)); assertNotNull(desk.sheet); picture("54-in-trash"); press("فتح للقراءة"); picture("55-read"); desk.closeSheet(); settle()
        store.deleteForever(listOf(store.note("a")!!)); settle(); picture("56-gone")
    }

    @Test fun `links have cards and notes of links get titles`() {
        val html = "<html><head><meta property=\"og:title\" content=\"كيف تكتب ملاحظات أفضل\"><meta property=\"og:image\" content=\"https://site.example/p.png\"></head></html>"
        val png = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(600, 400); erase(0xff3388aa.toInt()) }.let { org.jetbrains.skia.Image.makeFromBitmap(it).encodeToData()!!.bytes }
        loadPage = { url, _ -> if (url.endsWith(".png")) Loaded(png, "image/png", url) else Loaded(html.toByteArray(), "text/html; charset=utf-8", url) }
        start(listOf(note("a", "روابط", p("اقرأ") + p("https://site.example/article") + p("في سطر https://other.example/x مع كلام"))))
        until("the page") { File(folder.root, "links").listFiles().orEmpty().any { it.name.endsWith(".jpg") } && desk.previews[linkOf("https://site.example/article")!!] != null }
        until("the picture") { desk.thumbs.ready("link " + desk.previews[linkOf("https://site.example/article")!!]!!.picture!!.name) != null }; picture("60-card")
        val body = named("نص الملاحظة").boundsInRoot
        click(Offset(body.center.x, body.top + 80), button = PointerButton.Secondary); picture("61-card-menu"); press("عرض كنص بدل البطاقة"); assertTrue("data-link" in editing.doc.write().html)
        press("ملاحظة جديدة"); desk.keysTo(Zone.TEXT); settle(); type("https://site.example/new"); val id = desk.shown!!; desk.show("a"); settle()
        until("the title") { store.note(id)?.title == "كيف تكتب ملاحظات أفضل" }
    }

    @Test fun `an earlier version is brought back`() {
        start(listOf(note("a", "خطة", p("النص الأول قبل التعديل") + tableOf(listOf(listOf("س", "ص")))), note("bb", "بلا نسخ", p("نص"))))
        desk.show("a"); settle(); store.save(store.note("a")!!.copy(body = p("النص الثاني"), text = "النص الثاني")); saved(); desk.close(); desk.show("a"); settle()
        desk.askVersions(store.note("a")!!); until("the versions") { runCatching { named("استعادة هذه النسخة") }.isSuccess }; picture("70-versions"); press("استعادة هذه النسخة")
        until("the text") { "النص الأول" in editing.doc.text }; assertEquals(1, editing.doc.tables.size)
        desk.askVersions(store.note("bb")!!); settle(); picture("71-no-versions")
    }

    @Test fun `a backup is saved and opened`() {
        val zip = File(folder.newFolder(), "backup.zip")
        start(listOf(note("a", "أولى", p("نص")), note("bb", "ثانية", p("نص"))))
        desk.picker = Picker(saveAs = { zip }, zip = { zip })
        desk.section = Part.BACKUP; settle(); picture("72-backup"); press("حفظ نسخة احتياطية"); until("the backup") { desk.sheet != null }; picture("73-backup-saved"); assertTrue("${zip.path} ${zip.parentFile.list()!!.toList()}", zip.length() > 0); desk.closeSheet(); settle()
        store.deleteForever(listOf(store.note("a")!!)); settle(); press("فتح نسخة احتياطية"); until("the notes") { store.note("a") != null && desk.sheet != null }; picture("74-backup-opened"); desk.closeSheet(); settle()
        zip.writeText("not a zip"); press("فتح نسخة احتياطية"); until("the answer") { desk.sheet != null }; picture("75-no-backup")
    }

    @Test fun `folders are in the phone's order`() {
        start(folders = listOf("Work", "عمل", "2026", "أفكار", "بيت", "🏠 منزل", "apple", "تجارب").map { Folder(id = it, name = it) })
        assertEquals(listOf("🏠 منزل", "2026", "أفكار", "بيت", "تجارب", "عمل", "apple", "Work"), flatten(store.folders).map { it.folder.name })
    }
}
