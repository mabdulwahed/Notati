package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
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
}
