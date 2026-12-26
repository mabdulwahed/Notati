package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.write
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant

/** The folders, the list and what is done to the notes. */
class DeskTest : WindowTest() {
    private fun ago(minutes: Long) = Instant.now().minusSeconds(minutes * 60).toString()
    private fun note(title: String, html: String = "<p>نص $title</p>", minutes: Long = 0, folder: Folder? = null, change: (Note) -> Note = { it }) =
        parseHtml(html).write().let { change(Note(title = title, body = it.html, text = it.text, folderId = folder?.id, createdAt = ago(minutes))) }
    private fun task(done: Boolean, text: String) = "<li data-checked=\"$done\" data-type=\"taskItem\"><div><p>$text</p></div></li>"

    private val work = Folder(name = "العمل", icon = "briefcase"); private val meetings = Folder(name = "اجتماعات", parentId = work.id, icon = "users"); private val projects = Folder(name = "مشاريع 2026", parentId = work.id, icon = "rocket")
    private val home = Folder(name = "شخصي", icon = "user"); private val trips = Folder(name = "رحلات", parentId = home.id, icon = "plane")
    private val design = Label(name = "تصميم", color = "blue"); private val travel = Label(name = "سفر", color = "green"); private val urgent = Label(name = "عاجل", color = "orange")
    private val picture by lazy {
        val image = java.awt.image.BufferedImage(900, 420, java.awt.image.BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { color = java.awt.Color(0xcfe1e6); fillRect(0, 0, 900, 420); color = java.awt.Color.WHITE; for (x in 0..2) fillRoundRect(150 + x * 220, 50, 150, 400, 30, 30); color = java.awt.Color(0xf6e3ad); for (x in 0..2) fillRoundRect(170 + x * 220, 130 + x * 40, 110, 70, 14, 14) }
        java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
    }
    private fun many() = listOf(
        note("ملخص اجتماع التصميم", "<p>اتفقنا على <strong>اعتماد التصميم الجديد</strong> والبدء بالمحرر لأنه أصعب جزء، ثم ننتقل إلى القوائم والبحث.</p><h2>الخطوات التالية</h2><ul data-type=\"taskList\">${task(false, "إرسال صور الشاشات")}${task(true, "تحديد موعد المراجعة القادمة")}</ul>", 20, meetings) { it.copy(pinned = true, labels = listOf(design.id)) },
        note("مهام قبل الإطلاق", "<ul data-type=\"taskList\">${task(false, "تجربة المزامنة")}${task(false, "مراجعة نصوص الواجهة")}${task(true, "كتابة الخطة")}</ul>", 50, meetings),
        note("أسئلة لاجتماع الأحد", "<p>متى نبدأ التجربة؟ ومن يراجع النتائج؟</p>", 1500, meetings) { it.copy(color = "green") },
        note("موردو الأجهزة", "<p>مقارنة العروض الثلاثة ومدة الضمان والتسليم</p>", 5000, meetings),
        note("Design review notes", "<p>Spacing, icons and dark mode</p>", 7000, meetings),
        note("رحلة أبها", "<p>الفندق قريب من الممشى، والوصول عصر الخميس.</p>", 60, trips) { it.copy(color = "blue", labels = listOf(travel.id), quick = true) },
        note("فاتورة الغسالة", "<p>الضمان حتى نوفمبر 2028</p>", 60 * 24 * 40, home), note("كتب للقراءة", "<p>ثلاثة كتب من توصيات الأصدقاء.</p>", 90), note("", "<p>فكرة بلا عنوان</p><p>وسطر ثان</p>", 100),
        note("قائمة التسوق", "<ul data-type=\"taskList\">${task(false, "قهوة")}${task(false, "خبز")}${task(false, "تمر")}${task(true, "حليب")}</ul>", 30) { it.copy(color = "yellow") },
        note("قديمة", minutes = 9000) { it.copy(archived = true) }, note("محذوفة", minutes = 9000) { it.copy(trashed = true, trashedAt = ago(100)) },
    )
    private fun startMany(width: Int = 1440, height: Int = 880, prefs: (Prefs) -> Unit = {}) {
        start(many(), listOf(work, meetings, projects, home, trips), listOf(design, travel, urgent), width, height, prefs)
        // The first note gets its picture as a person gives it.
        desk.go(Place.InFolder(meetings.id)); settle(); val e = desk.open!!.editing
        e.select(e.doc.endOf(0)); desk.open!!.addPictures(listOf(Picture("shot.png", "image/png", picture))); desk.open!!.save()
        val n = store.note(desk.open!!.id)!!; store.save(n.copy(updatedAt = ago(20)), touch = false); settle()
    }
    private fun names() = desk.listed.map { it.title }
    private fun find(title: String) = store.notes.first { it.title == title }
    private fun rightClick(name: String) = click(named(name).boundsInRoot.center, button = PointerButton.Secondary)
    private fun isThere(name: String) = nodes().any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true }

    @Test fun `the window as in the design`() {
        startMany(); picture("1-main")
        desk.prefs.dark = true; picture("2-dark"); desk.prefs.dark = false
        press("كل الملاحظات"); press("عرض شبكي"); picture("3-grid-all"); rightClick("موردو الأجهزة"); picture("3-grid")
        key(Key.Escape); assertNull(desk.menu); key(Key.Escape)
        key(Key.F, ctrl = true); type("الضمان"); picture("4-search"); assertEquals(listOf("موردو الأجهزة", "فاتورة الغسالة"), names())
        key(Key.Enter); picture("4-search-open"); key(Key.Escape)
        for (part in Part.entries) { desk.section = part; picture("5-settings-${part.name.lowercase()}") }
        desk.section = null; desk.prefs.english = true; settle(); press("All notes"); press(Tongue.of(true).say("list_view")); picture("6-english")
    }

    @Test fun `a small window, and large letters`() {
        startMany(900, 560); picture("7-small"); desk.prefs.text = TextLook(paired = true, arabic = 140, english = 90); picture("7-large"); assertTrue(isThere("نص الملاحظة"))
    }

    @Test fun `a new note is kept once something is in it`() {
        startMany(); press("كل الملاحظات"); val before = store.notes.size
        key(Key.N, ctrl = true); assertEquals(before, store.notes.size); picture("new")
        press("رحلات"); assertEquals("an empty note does not stay", before, store.notes.size)
        press("ملاحظة جديدة"); type("حقيبة"); key(Key.Enter); type("جواز السفر"); time += 1000; Thread.sleep(500); settle()
        assertEquals("حقيبة", desk.notes.first().title); assertEquals(trips.id, find("حقيبة").folderId); assertEquals("جواز السفر", find("حقيبة").text)
        // Emptied again, it goes.
        desk.open!!.let { it.title = it.title.copy(""); it.editing.selectAll(); it.editing.backspace() }; press("شخصي"); assertEquals(before, store.notes.size)
    }

    @Test fun `deleting, undoing and the trash`() {
        startMany(); val first = desk.open!!.id
        key(Key.Delete); assertTrue(store.note(first)!!.trashed); assertNotEquals(first, desk.open!!.id); assertTrue(isThere("تراجع")); picture("undo")
        press("تراجع"); assertFalse(store.note(first)!!.trashed); assertTrue(store.note(first)!!.pinned)
        press("المحذوفة مؤخراً"); picture("trash"); desk.keysTo(Zone.TEXT); settle(); val text = desk.open!!.editing.doc.text; type("م"); assertEquals("a note in the trash is only read", text, desk.open!!.editing.doc.text)
        press("استعادة"); assertFalse(find("محذوفة").trashed); assertTrue(desk.notes.isEmpty())
        press("كل الملاحظات"); click(named("محذوفة").boundsInRoot.center); key(Key.Delete); press("المحذوفة مؤخراً"); key(Key.Delete); picture("forever"); key(Key.Enter); assertTrue(store.notes.none { it.title == "محذوفة" })
        saved(); close(); start(); assertTrue(store.notes.none { it.title == "محذوفة" }); assertNotNull(store.note(first))
    }

    @Test fun `the menu of a note`() {
        startMany(); rightClick("موردو الأجهزة"); picture("menu-note"); press("أرشفة"); assertTrue(find("موردو الأجهزة").archived); assertFalse("موردو الأجهزة" in names())
        rightClick("مهام قبل الإطلاق"); press("لون الملاحظة"); picture("color"); press("وردي"); assertEquals("pink", find("مهام قبل الإطلاق").color)
        rightClick("مهام قبل الإطلاق"); press("نقل إلى مجلد"); picture("move"); press("رحلات"); assertEquals(trips.id, find("مهام قبل الإطلاق").folderId)
        rightClick("أسئلة لاجتماع الأحد"); press("الوسوم"); press("عاجل"); picture("labels"); key(Key.Enter); assertEquals(listOf(urgent.id), find("أسئلة لاجتماع الأحد").labels); assertEquals(listOf(urgent.id), desk.prefs.recentLabels)
        rightClick("أسئلة لاجتماع الأحد"); press("إنشاء نسخة"); assertNotNull(find("أسئلة لاجتماع الأحد (نسخة)"))
    }

    @Test fun `folders and labels are made, named and deleted`() {
        startMany(); press("مجلد جديد"); type("العمل"); key(Key.Enter); assertNotNull("one name in one place", desk.sheet); picture("folder")
        type(" ٢"); press("star"); press("إنشاء"); val new = store.folders.first { it.name == "العمل ٢" }; assertEquals("star", new.icon); assertEquals(Place.InFolder(new.id), desk.place)
        rightClick("العمل ٢"); picture("menu-folder"); press("إعادة تسمية"); type("أرشيف"); key(Key.Enter); assertEquals("أرشيف", store.folders.first { it.id == new.id }.name)
        rightClick("أرشيف"); press("نقل"); press("شخصي"); assertEquals(home.id, store.folders.first { it.id == new.id }.parentId)
        rightClick("العمل"); press("ترتيب المجلدات"); picture("arrange"); key(Key.Escape)
        press("اجتماعات"); val inside = desk.notes.size; assertTrue(inside > 0); rightClick("اجتماعات"); press("حذف"); picture("confirm"); key(Key.Enter); assertTrue(store.folders.none { it.id == meetings.id })
        assertEquals("its notes go to the one over it", inside, store.notes.count { it.folderId == work.id }); assertEquals(Place.All, desk.place)
        press("وسم جديد"); type("بيت"); press("أحمر"); press("إنشاء"); assertEquals("red", store.labels.first { it.name == "بيت" }.color)
        desk.close(); settle(); rightClick("تصميم"); press("حذف"); key(Key.Enter); assertTrue(store.notes.none { design.id in it.labels })
        press("طي المجلد العمل"); assertFalse(isThere("مشاريع 2026")); press("فتح المجلد العمل"); assertTrue(isThere("مشاريع 2026"))
    }

    @Test fun `several notes at once`() {
        startMany(); click(named("مهام قبل الإطلاق").boundsInRoot.center); click(named("موردو الأجهزة").boundsInRoot.center, shift = true)
        assertEquals(3, desk.many.size); picture("several"); key(Key.Delete); assertEquals(4, store.notes.count { it.trashed })
        press("تراجع"); assertEquals(1, store.notes.count { it.trashed })
    }

    @Test fun `tasks are ticked from the list, also of the open note`() {
        startMany(); val open = desk.open!!
        press("إرسال صور الشاشات"); assertTrue(open.editing.doc.lines.none { it.item?.checked == false }); assertFalse(store.note(open.id)!!.hasOpenTask)
        press("تراجع"); assertTrue(store.note(open.id)!!.hasOpenTask); assertTrue(desk.open!!.editing.doc.lines.any { it.item?.checked == false })
        press("تجربة المزامنة"); assertEquals(1, Regex("data-checked=\"false\"").findAll(find("مهام قبل الإطلاق").body).count())
    }

    @Test fun `a picture leaves with its note, and stays for one that has it too`() {
        startMany(); val open = desk.open!!; val att = store.note(open.id)!!.attachments.single(); val file = store.fileOf(att); assertTrue(file.exists())
        desk.keysTo(Zone.TEXT); settle(); key(Key.A, ctrl = true); key(Key.C, ctrl = true)
        press("ملاحظة جديدة"); type("أخرى"); key(Key.Enter); key(Key.V, ctrl = true); desk.open!!.save(); assertEquals(att.id, find("أخرى").attachments.single().id)
        val copy = desk.open!!.id; desk.deleteForever(listOf(store.note(open.id)!!)); saved(); assertTrue(file.exists())
        desk.deleteForever(listOf(store.note(copy)!!)); saved(); assertFalse(file.exists())
    }

    @Test fun `all is there after opening again`() {
        startMany { it.start = Start.LAST }; desk.prefs.sort = Sort.TITLE; desk.prefs.folded = listOf(home.id); click(named("موردو الأجهزة").boundsInRoot.center); desk.keysTo(Zone.TEXT); settle(); key(Key.MoveEnd, ctrl = true); type(" وأكثر"); desk.close(); saved()
        val before = Triple(store.notes.sortedBy { it.id }, store.folders.sortedBy { it.id }, store.labels.sortedBy { it.id }); close()
        start(); assertEquals(before, Triple(store.notes.sortedBy { it.id }, store.folders.sortedBy { it.id }, store.labels.sortedBy { it.id }))
        assertEquals("موردو الأجهزة", desk.open!!.title.text); assertEquals(Sort.TITLE, desk.prefs.sort); assertEquals(listOf(home.id), desk.prefs.folded); assertFalse(store.emptied)
    }

    @Test fun `a thousand notes stay quick`() {
        start((1..1000).map { note("ملاحظة $it", "<p>${"كلمات كثيرة في النص. ".repeat(30)}</p>", it.toLong()) }); desk.keysTo(Zone.TEXT); settle()
        val begin = System.nanoTime(); type("سطر من الكلام"); desk.open!!.save(); settle(); val each = (System.nanoTime() - begin) / 14e6
        println("$each ms a letter beside 1000 notes"); assertTrue("$each", each < 80)
        key(Key.F, ctrl = true); val at = System.nanoTime(); type("999"); println("${(System.nanoTime() - at) / 3e6} ms a letter of a search in 1000 notes"); assertEquals(1, desk.found.size)
    }

    @Test fun `every word that is said is in both languages`() {
        val said = File("src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { f -> Regex("""\b(?:t|say|count)\((?:if \([^"]*\) )?"([a-z_]+)"(?: else "([a-z_]+)")?""").findAll(f.readText()).flatMap { it.groupValues.drop(1) } }.filter { it.isNotEmpty() }.toMutableSet()
        said += Sort.entries.map { it.label } + Start.entries.map { it.label } + Part.entries.map { it.title } + (NOTE_COLORS.keys + LABEL_COLORS.keys).map { "color_$it" } + listOf("empty_all", "empty_inbox", "empty_quick", "empty_todo", "empty_archive", "empty_trash", "empty_folder", "empty_label")
        assertTrue(said.size > 80)
        for (english in listOf(false, true)) assertEquals(emptyList<String>(), said.filterNot(Tongue.of(english)::has).filterNot { it.endsWith("_") })
    }

    @Test fun `dates and numbers of things`() {
        val (ar, en) = Tongue.of(false) to Tongue.of(true)
        assertEquals("لا ملاحظات، ملاحظتان، 3 ملاحظات، 11 ملاحظة", listOf(0, 2, 3, 11).joinToString("، ") { ar.count("note_count", it) }); assertEquals("1 note", en.count("note_count", 1))
        val at = java.time.LocalDate.of(2026, 3, 5); val iso = at.atTime(9, 42).atZone(java.time.ZoneId.systemDefault()).toInstant().toString()
        assertEquals("9:42 ص", ar.date(iso, true, at)); assertEquals("أمس", ar.date(iso, true, at.plusDays(1))); assertEquals("الخميس", ar.date(iso, true, at.plusDays(3))); assertEquals("5 مارس", ar.date(iso, true, at.plusDays(30)))
        assertEquals("5 March 2026, 9:42 AM".take(7), en.date(iso, false, at.plusDays(30)).take(7))
    }

    private fun doubleClick(name: String) = click(named(name).boundsInRoot.center, times = 2)
    private fun drag(name: String, by: Float) {
        val from = named(name).boundsInRoot.center
        mouse(PointerEventType.Move, from, false); mouse(PointerEventType.Press, from, true); time += 30
        for (i in 1..4) { mouse(PointerEventType.Move, from + Offset(by * i / 4, 0f), true); settle() }
        mouse(PointerEventType.Release, from + Offset(by, 0f), false); pause()
    }

    @Test fun `two clicks open a note in a window of its own, and it is open only there`() {
        startMany(); val id = find("موردو الأجهزة").id
        doubleClick("موردو الأجهزة"); assertEquals(1, desk.windows.size); val window = desk.windows.single()
        assertEquals(id, window.open!!.id); assertNull(desk.open); assertEquals(id, desk.away); picture("window-main")
        val alone = ImageComposeScene(1200, 760, Density(1f), here) { NoteShell(window) }
        repeat(4) { time += 20; alone.render(time * 1_000_000) }; File("build/screens/window-note.png").writeBytes(alone.render(time * 1_000_000).encodeToData()!!.bytes); alone.close()
        // What is written there is kept, also when the note is changed from the list at that moment.
        window.open!!.editing.let { it.select(it.doc.text.length); it.type(" جديد") }
        rightClick("موردو الأجهزة"); assertFalse(window.open === desk.open); press("لون الملاحظة"); press("وردي"); assertTrue(store.note(id)!!.text.endsWith("جديد")); assertEquals("pink", store.note(id)!!.color)
        press("مهام قبل الإطلاق"); assertNull(desk.away); assertNotNull(desk.open); press("موردو الأجهزة"); assertEquals(id, desk.away)
        doubleClick("موردو الأجهزة"); assertEquals(1, desk.windows.size); assertTrue(window.front > 0)
        // Closed, it comes back with what can be undone.
        window.leaveWindow(); settle(); assertTrue(desk.windows.isEmpty()); assertEquals(id, desk.open!!.id); desk.open!!.editing.undo(); assertFalse(desk.open!!.editing.doc.text.endsWith("جديد"))
    }

    @Test fun `what is done in the window of a note`() {
        startMany(); val id = find("موردو الأجهزة").id
        doubleClick("موردو الأجهزة"); val window = desk.windows.single(); fun now() = listOf(store.note(id)!!)
        window.archive(now(), true); settle(); assertTrue(store.note(id)!!.archived); assertEquals("the window stays", id, window.open!!.id); assertNotNull("the list goes on to another", desk.open)
        window.undoSaid(); settle(); assertFalse(store.note(id)!!.archived)
        window.open!!.let { it.title = it.title.copy("اسم آخر") }; window.trash(now()); settle(); assertTrue(desk.windows.isEmpty()); assertTrue(store.note(id)!!.trashed); assertEquals("اسم آخر", store.note(id)!!.title)
        press("تراجع"); assertFalse(store.note(id)!!.trashed)
        doubleClick("اسم آخر"); desk.windows.single().open!!.editing.type("آخر حرف "); desk.closeAll(); assertTrue("closing the app keeps it", "آخر حرف" in store.note(id)!!.text)
    }

    @Test fun `two clicks in the grid and in a search`() {
        startMany(); press("كل الملاحظات"); press("عرض شبكي"); doubleClick("موردو الأجهزة"); assertEquals(1, desk.windows.size); assertNull(desk.open); assertNull(desk.away)
        press("موردو الأجهزة"); assertEquals(1, desk.windows.single().front); desk.windows.single().leaveWindow(); assertNull(desk.open)
        press("كتب للقراءة"); pause(); assertNotNull(desk.open); key(Key.Escape)
        key(Key.F, ctrl = true); type("الضمان"); doubleClick("موردو الأجهزة"); assertNotNull(desk.away); press("إعادتها إلى هنا"); assertNotNull(desk.open); assertTrue(desk.windows.isEmpty())
        click(named("فاتورة الغسالة").boundsInRoot.center); pause(); click(named("فاتورة الغسالة").boundsInRoot.center); assertTrue("two slow clicks are not a double one", desk.windows.isEmpty())
    }

    @Test fun `the columns are as wide as they are pulled`() {
        startMany(); val list = { named("موردو الأجهزة").boundsInRoot.width }; val before = list()
        drag("عرض عمود الملاحظات", -120f); assertEquals(before + 120, list(), 3f); picture("columns")
        val wide = list(); drag("عرض عمود المجلدات", 40f); assertEquals("only the folders get narrower", wide, list(), 2f); assertTrue(desk.prefs.sideWidth in 190..260)
        drag("عرض عمود الملاحظات", -2000f); assertTrue("room is left for the note", named("نص الملاحظة").boundsInRoot.width >= 370)
        val kept = desk.prefs.listWidth; saved(); close(); start(); assertEquals(kept, desk.prefs.listWidth)
        click(named("عرض عمود الملاحظات").boundsInRoot.center, times = 2); assertEquals(0, desk.prefs.listWidth)
        desk.prefs.english = true; settle(); drag("Width of the notes column", 60f); assertTrue(desk.prefs.listWidth > 400)
    }

    @Test fun `a note beside the grid`() {
        startMany(); press("كل الملاحظات"); press("عرض شبكي"); assertNull(desk.open)
        press("Design review notes"); assertNotNull(desk.open); assertTrue("the grid stays", isThere("كتب للقراءة")); picture("grid-beside")
        // The pressed one is still in view, though the grid has fewer columns.
        assertTrue(named("Design review notes").boundsInRoot.let { it.top >= 0 && it.top < 800 && it.height > 40 })
        press("ملخص اجتماع التصميم"); picture("grid-beside-2"); assertEquals("ملخص اجتماع التصميم", desk.open!!.title.text)
        val before = named("نص الملاحظة").boundsInRoot.width; drag("عرض عمود الملاحظات", 100f); assertEquals(before + 100, named("نص الملاحظة").boundsInRoot.width, 3f); assertTrue(desk.prefs.besideWidth > 0); assertEquals(0, desk.prefs.listWidth)
        press("إغلاق الملاحظة"); assertNull(desk.open); picture("grid-closed")
        press("قائمة التسوق"); key(Key.Escape); assertNull(desk.open); pause()
        press("قائمة التسوق"); key(Key.Delete); assertTrue(find("قائمة التسوق").trashed); assertNotNull(desk.open)
    }

    @Test fun `a note beside the grid in a small window`() { startMany(900, 560); press("كل الملاحظات"); press("عرض شبكي"); press("ملخص اجتماع التصميم"); picture("grid-small"); assertTrue(named("نص الملاحظة").boundsInRoot.width >= 370) }
}
