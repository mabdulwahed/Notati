package io.github.mabdulwahed.notati.editor

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import io.github.mabdulwahed.notati.text.*
import io.github.mabdulwahed.notati.ui.Light
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.random.Random

private const val WIDE = 800

/** The editor's view, typed in the way a keyboard does it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ar-w400dp-h800dp-xhdpi", application = android.app.Application::class)
class NoteEditTextTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val view = NoteEditText(activity, Light.editor).also { activity.setContentView(it); it.requestFocus() }
    private val keys: InputConnection = view.onCreateInputConnection(EditorInfo())!!

    private fun load(html: String) { view.load(parseHtml(html)); layout() }
    private fun layout() {
        view.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, 720, view.measuredHeight)
    }
    private fun check() {
        assertEquals(view.doc.text + "\n", view.text.toString())
        view.draw(Canvas(Bitmap.createBitmap(720, 1600, Bitmap.Config.ARGB_8888)))
    }
    private fun type(s: String) { keys.commitText(s, 1); check() }
    private fun html() = view.doc.write().html
    private fun same(html: String) = assertTrue(html(), sameHtml(html, html()))
    private fun looks() = view.doc.lines.indices.map { i -> view.text.getSpans(view.doc.startOf(i), view.doc.endOf(i) + 1, LineSpan::class.java).single { view.text.getSpanStart(it) == view.doc.startOf(i) }.look }

    /** Lives as long as a window does: closing it would throw away what is kept of the drawn text. */
    private val screen = lazy { HardwareRenderer().apply { start() } }
    @After fun closeScreen() { if (screen.isInitialized()) screen.value.destroy() }

    /** What the screen shows. It keeps the drawn text in blocks, which a bitmap's canvas does not. */
    private fun onScreen(height: Int): Bitmap {
        val node = RenderNode("note").apply { setPosition(0, 0, WIDE, height) }
        val canvas = node.beginRecording(WIDE, height)
        canvas.drawColor(Color.WHITE)
        view.draw(canvas)
        node.endRecording()
        return ImageReader.newInstance(WIDE, height, PixelFormat.RGBA_8888, 1).use { reader ->
            screen.value.setSurface(reader.surface)
            screen.value.setContentRoot(node)
            screen.value.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage().use { image ->
                val plane = image.planes[0]
                Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(plane.buffer) }
            }.also { screen.value.setSurface(null) }
        }
    }
    /** As wide as the activity, which lays its page out by itself too. */
    private fun fill() { view.measure(View.MeasureSpec.makeMeasureSpec(WIDE, View.MeasureSpec.EXACTLY), 0); view.layout(0, 0, WIDE, view.measuredHeight) }
    private fun onPaper(height: Int) = Bitmap.createBitmap(WIDE, height, Bitmap.Config.ARGB_8888).also { Canvas(it).apply { drawColor(Color.WHITE); view.draw(this) } }
    /** The rows of a picture that have something dark on them. */
    private fun inked(b: Bitmap) = (0 until b.height).filter { y -> (0 until WIDE).count { x -> Color.red(b.getPixel(x, y)) < 128 } > 3 }
    private fun assertShownInPlace(name: String) {
        val height = view.height
        val (screen, paper) = onScreen(height) to onPaper(height)
        File("build/screens").mkdirs()
        for ((kind, b) in listOf("screen" to screen, "paper" to paper)) File("build/screens/$name-$kind.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val (a, b) = inked(screen).toSet() to inked(paper).toSet()
        assertTrue(b.size > 100)
        val apart = (a - b).size + (b - a).size
        assertTrue("$apart rows of ${b.size} differ", apart < b.size / 20)
    }

    private val pasted = "<table><tbody><tr><td>MACHINE MODEL</td><td>KDT KE-396JC</td></tr><tr><td>DESCRIPTION</td><td>Soft-Forming Edge Bander</td></tr><tr><td>ORIGIN</td><td>China</td></tr><tr><td></td><td></td></tr></tbody></table><p></p>" +
        "<table><tbody><tr><td>OVERVIEW &amp; FUNCTIONS</td><td></td></tr></tbody></table><p></p>" +
        "<table><tbody><tr><td>The KE-396JC Soft-Forming Edge Bander features servo-controlled profile milling, tape scoring and gluing, servo-controlled pressing, fine trimming, end cutting, scraping, flat scraping, and buffing.</td></tr></tbody></table><p></p>" +
        "<table><tbody><tr><td>GENERAL FEATURES</td><td></td></tr></tbody></table><ul>" +
        listOf("Four edge profiles" to "It can process four edge profiles: full arc, beveled straight, duckbill arc, and beveled arc.", "One-touch profile switching" to "It features servo control and supports one-touch profile switching for higher efficiency.",
            "Servo profile milling" to "The servo profile milling unit features four servo axes for precise cutter control and supports quick profile switching. Two counter-rotating cutters for each profile minimize edge chipping and tape lifting.",
            "Servo pressing" to "The servo pressing unit supports one-touch profile switching for precise pressing.", "Tape grooving" to "The tape grooving unit features servo-controlled grooving height adjustment, with a position indicator for quick grooving depth adjustment.",
        ).joinToString("") { (a, b) -> "<li><p><strong>$a:</strong> $b</p></li>" }.repeat(8) + "</ul>" // long enough for many blocks

    /** A note that is on the screen, as it is after it was opened. */
    private fun open(html: String) { view.load(parseHtml(html)); fill(); shadowOf(Looper.getMainLooper()).idle(); fill(); onScreen(view.height) }

    @Test fun `the text after a table stays below it when a note is opened`() {
        view.load(parseHtml(pasted))
        fill()
        onScreen(view.height) // the tables come only after this frame
        shadowOf(Looper.getMainLooper()).idle()
        fill()
        assertShownInPlace("pasted-from-word")
    }

    @Test fun `the text after a table moves down when a cell gets longer`() {
        open(pasted)
        view.writeCell(Cell(view.doc.tables[0].id, 3, 1), "a long text in the last cell ".repeat(8)); fill()
        assertShownInPlace("longer-cell")
    }

    @Test fun `the text below a line moves down when it becomes a heading`() {
        open("<p>abc</p>" + pasted)
        view.edit { _, _, _ -> Edited(parseHtml("<h1>abc</h1>$pasted"), 0) }; fill()
        assertShownInPlace("higher-line")
    }

    @Test fun `a list goes on with enter and ends with a second one`() {
        load("<ul><li><p>أول</p></li></ul>")
        view.setSelection(3)
        type("\n"); type("ثان"); type("\n"); type("\n"); type("نص")
        same("<ul><li><p>أول</p></li><li><p>ثان</p></li></ul><p>نص</p>")
        assertEquals(listOf(Marker.Bullet, Marker.Bullet, null), looks().map { it.marker })
    }

    @Test fun `a word is composed letter by letter`() {
        load("")
        view.toggle(Style.BOLD)
        for (word in listOf("م", "مر", "مرح", "مرحبا")) { keys.setComposingText(word, 1); check() }
        keys.commitText("مرحبا", 1)
        view.toggle(Style.BOLD)
        type(" ")
        keys.setComposingText("بك", 1); keys.finishComposingText()
        same("<p><strong>مرحبا</strong> بك</p>")
        assertEquals(8, view.selectionStart)
    }

    @Test fun `the keyboard corrects a word`() {
        load("<p>helo <strong>world</strong></p>")
        keys.setComposingRegion(0, 4)
        keys.setComposingText("hello", 1); keys.finishComposingText(); check()
        same("<p>hello <strong>world</strong></p>")
        assertEquals(5, view.selectionStart)
    }

    @Test fun `backspace at the start of a point takes it out of the list`() {
        load("<ul><li><p>أول</p></li><li><p>ثان</p></li></ul>")
        view.setSelection(4)
        keys.deleteSurroundingText(1, 0); check()
        same("<ul><li><p>أول</p></li></ul><p>ثان</p>")
        view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)); check()
        assertEquals("أولثان", view.doc.text)
        view.undo(); view.undo(); check()
        same("<ul><li><p>أول</p></li><li><p>ثان</p></li></ul>")
        view.redo(); check()
        same("<ul><li><p>أول</p></li></ul><p>ثان</p>")
    }

    @Test fun `the last line break cannot be deleted`() {
        load("<p>أب</p>")
        view.setSelection(2)
        keys.deleteSurroundingText(0, 1); check()
        view.selectAll()
        type("ج")
        same("<p>ج</p>")
        view.selectAll(); keys.commitText("", 1); check()
        assertEquals("", view.doc.text)
    }

    @Test fun `typed letters are undone together`() {
        load("<p>أ</p>")
        view.setSelection(1)
        for (c in "بتث") type("$c")
        view.undo(); check()
        assertEquals("أ", view.doc.text)
        view.redo(); check()
        assertEquals("أبتث", view.doc.text)
    }

    @Test fun `an address becomes a link`() {
        load("")
        for (c in "www.example.com x") type("$c")
        same("""<p><a target="_blank" rel="noopener noreferrer nofollow" href="https://www.example.com">www.example.com</a> x</p>""")
    }

    private val address = "https://www.example.com/i-replaced-one-app-with-another/?taid=6b2bf015ee45b30001cc564e&utm_campaign=trueanthem&utm_medium=social&utm_source=twitter"

    @Test fun `a pasted address opens with a tap`() {
        load("")
        type(address)
        same("<p>${address.replace("&", "&amp;")}</p>")
        assertEquals(address, view.text.getSpans(0, 5, LetterSpan::class.java).single().href)
        var opened = ""
        view.onOpenLink = { opened = it }
        layout()
        tap(60f, middleOf(0))
        assertEquals(address, opened)
    }

    private fun idle() { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); layout() }
    private fun sites() = view.text.getSpans(0, view.text.length, SiteSpan::class.java).sortedBy { view.text.getSpanStart(it) }.map { it.site }

    /** The window has another width than the one the tests give the view, and what is as wide as the view is made again after each change of it. */
    private fun settled() { idle(); view.refresh(); layout(); check() }
    private fun cards() = view.text.getSpans(0, view.text.length, CardSpan::class.java)

    @Test fun `an address alone on its line is a card that opens and has a menu`() {
        load("<p>قبل</p><p>https://a.org/x </p><ul><li><p>https://b.org</p></li></ul><p>في https://c.org جملة</p><h2>https://d.org</h2>")
        view.setSelection(0); settled()
        assertEquals(2, cards().size)
        assertEquals(listOf("c.org", "d.org"), sites())
        val x = view.width / 2f
        var opened = ""
        view.onOpenLink = { opened = it }
        tap(x, middleOf(1)); assertEquals("https://a.org/x", opened)
        var held: Mark? = null
        view.onHoldLink = { held = it }
        view.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, middleOf(1), 0))
        assertTrue(view.performLongClick())
        assertEquals("https://a.org/x", held?.href)
        opened = ""
        view.dispatchTouchEvent(MotionEvent.obtain(0, 900, MotionEvent.ACTION_UP, x, middleOf(1), 0))
        assertEquals("", opened)

        // The title that arrives changes the card and not its height.
        val height = view.layout.height
        view.previewOf = { if (it == "https://a.org/x") LinkPreview("A title", null) else null }
        settled()
        assertEquals(listOf("A title"), cards().mapNotNull { it.preview?.title })
        assertEquals(height, view.layout.height)

        // At the cursor it is an address that can be changed.
        view.setSelection(view.doc.endOf(1)); settled()
        assertEquals(1, cards().size)
        view.setSelection(0); settled()
        assertEquals(2, cards().size)

        view.change { d, _, _ -> d.showLinkAsText(1, true) }; settled()
        assertEquals(1, cards().size)
        assertEquals(listOf("a.org", "c.org", "d.org"), sites())
        val written = view.doc.write().html
        assertTrue(written, "data-link=\"text\"" in written)
        load(written); view.setSelection(0); settled()
        assertEquals("kept with the note", 1, cards().size)
    }

    @Test fun `taking a link out`() {
        fun out(html: String, line: Int, cursor: Int): Pair<String, Int> {
            val doc = parseHtml(html)
            val link = (doc.marks + doc.addresses).first { doc.lineAt(it.start) == line }
            return doc.withoutLink(link, cursor, cursor).let { it.doc.text to it.start }
        }
        assertEquals("a\nb" to 2, out("<p>a</p><p>https://a.org</p><p>b</p>", 1, 16))
        assertEquals("b" to 0, out("<p>https://a.org</p><p>b</p>", 0, 5))
        assertEquals("" to 0, out("<p>https://a.org</p>", 0, 13))
        assertEquals("في جملة" to 7, out("<p>في https://c.org جملة</p>", 0, 21))
        assertEquals("في هذا" to 2, out("<p>في <a href=\"https://c.org\">هذا</a></p>", 0, 2))
        // The rest of a paragraph does not join the one before.
        val rest = parseHtml("<p>a</p><p>https://a.org<br>b</p>").let { it.withoutLink(it.addresses.single(), 0, 0).doc }
        assertEquals("<p dir=\"auto\">a</p><p dir=\"auto\">b</p>", rest.write().html)
    }

    @Test fun `an address is shown as its site until the cursor is at it`() {
        load("<p>قبل</p><p data-link=\"text\">${address.replace("&", "&amp;")}</p><p>اقرأ <a href=\"https://a.org/x\">https://a.org/x</a> ثم <a href=\"https://b.org\">هذا</a></p><p>بعد</p>")
        view.setSelection(0); idle(); check()
        assertEquals(listOf("example.com", "a.org"), sites())
        assertEquals("one row each", 4, view.layout.lineCount - 1)
        val before = view.doc
        view.setSelection(view.doc.endOf(1)); idle(); check()
        assertEquals(listOf("a.org"), sites())
        assertTrue(view.layout.lineCount > 6)
        keys.deleteSurroundingText(1, 0); idle(); check()
        assertEquals(address.dropLast(1), view.doc.textOf(1))
        assertEquals(listOf("a.org"), sites())
        view.undo()
        view.setSelection(1); idle(); check()
        assertEquals(before, view.doc)
        assertEquals(listOf("example.com", "a.org"), sites())
        var opened = ""
        view.onOpenLink = { opened = it }
        // Both halves of the name open it, and the empty space beside it does not.
        val row = view.layout.getLineForOffset(view.doc.startOf(1))
        val (left, right) = view.totalPaddingLeft + view.layout.getLineLeft(row) to view.totalPaddingLeft + view.layout.getLineRight(row)
        assertTrue("$left $right", right - left in 60f..400f)
        for (x in listOf(left + 8, right - 8)) { opened = ""; tap(x, middleOf(1)); assertEquals("$left $right $x", address, opened) }
        opened = ""
        tap(if (left > 200) left - 100 else right + 100, middleOf(1)); assertEquals("", opened)
    }

    @Test fun `every row of a long line is as high as the first`() {
        for (text in listOf(address.repeat(2), "كلمات عربية كثيرة في سطر واحد ".repeat(12), "كلمات and English words together ".repeat(12), "<strong>عريض</strong> ثم نص عادي طويل ".repeat(12))) {
            load("<p>${text.replace("&", "&amp;")}</p>")
            view.setSelection(1); idle()
            val l = view.layout
            val heights = (0 until l.lineCount - 1).map { l.getLineBottom(it) - l.getLineTop(it) }
            assertTrue("$heights", heights.size > 4 && heights.max() - heights.min() <= 4)
        }
    }

    private fun tap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) view.dispatchTouchEvent(MotionEvent.obtain(now, now + 20, action, x, y, 0))
        check()
    }

    private fun middleOf(line: Int): Float { val l = view.layout.getLineForOffset(view.doc.startOf(line)); return (view.layout.getLineTop(l) + view.layout.getLineBottom(l)) / 2f }

    @Test fun `a tap on the box finishes the task, on the arrow closes the section`() {
        val task = { done: Boolean, t: String -> """<li data-type="taskItem" data-checked="$done"><label><input type="checkbox"><span></span></label><div><p>$t</p></div></li>""" }
        load("""<ul data-type="taskList">${task(false, "أول")}${task(false, "second")}</ul><details open=""><summary>عنوان</summary><div data-type="detailsContent"><p>داخل</p></div></details><p>بعد</p>""")
        tap(720 - 30f, middleOf(0))
        assertEquals("second\nأول\nعنوان\nداخل\nبعد", view.doc.text)
        assertTrue(looks()[1].done)
        layout()
        tap(30f, middleOf(0)) // English starts from the left, and so does its box
        assertTrue(looks()[0].done)
        layout()
        val before = view.layout.height
        tap(720 - 30f, middleOf(2))
        assertTrue(view.doc.isFolded(3))
        layout()
        assertTrue("${view.layout.height} < $before", view.layout.height < before - 30)
        view.setSelection(view.doc.startOf(3) + 1)
        assertEquals(view.doc.endOf(2), view.selectionStart)
    }

    @Test fun `each line starts from the side of its language, an empty one from that of the line before`() {
        load("<p>عربي</p><p></p><ul><li><p>one</p></li><li><p></p></li></ul><p>123</p>")
        assertEquals(listOf(true, true, false, false, false), looks().map { it.rtl })
        assertEquals(listOf(-1, -1, 1, 1, 1), view.doc.lines.indices.map { view.layout.getParagraphDirection(view.layout.getLineForOffset(view.doc.startOf(it))) })
    }

    @Test fun `styles stay where they are while the text around them changes`() {
        val random = Random(7)
        load("<h2>عنوان</h2><p>نص <strong>عريض</strong> بعده</p><ul><li><p>أ</p></li><li><p>ب</p></li></ul><details open=\"\"><summary>قسم</summary><div data-type=\"detailsContent\"><p>داخل</p></div></details><p>end</p>")
        repeat(400) { round ->
            val n = view.doc.text.length
            val a = random.nextInt(n + 1)
            val b = minOf(n, a + if (random.nextInt(3) == 0) random.nextInt(8) else 0)
            when (random.nextInt(10)) {
                0 -> { view.setSelection(a, b); view.toggle(Style.entries[1 + random.nextInt(6)]) }
                1 -> { view.setSelection(a, b); view.change { d, x, y -> d.toggleList(ListKind.entries[random.nextInt(3)], x, y) } }
                2 -> { view.setSelection(a, b); view.change { d, x, y -> d.setHeading(random.nextInt(3), x, y) } }
                3 -> view.undo()
                4 -> view.redo()
                5 -> { view.setSelection(a); keys.deleteSurroundingText(1, 0) }
                6 -> { view.setSelection(a, b); keys.commitText("\n", 1) }
                7 -> { view.setSelection(a); keys.setComposingText("كل", 1); keys.setComposingText("كلمة", 1); keys.finishComposingText() }
                else -> { view.setSelection(a, b); keys.commitText(listOf("x", "س ", "a\nb")[random.nextInt(3)], 1) }
            }
            assertEquals("round $round", view.doc.text + "\n", view.text.toString())
            // Drawn step by step, it has to be the same as drawn at once.
            val fresh = NoteEditText(activity, Light.editor).also { it.load(view.doc) }
            assertEquals("round $round", describe(fresh), describe(view))
            if (round % 5 == 0) {
                layout()
                fresh.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), 0); fresh.layout(0, 0, 720, fresh.measuredHeight)
                assertEquals("round $round", rows(fresh), rows(view))
            }
        }
        check()
        assertFalse(view.doc.text.isEmpty())
    }

    @Test fun `typing in a very long note is quick`() {
        load("<p>سطر فيه <strong>كلمة</strong> عريضة ونص بعدها</p>".repeat(3000))
        view.setSelection(view.doc.startOf(1500) + 3)
        repeat(20) { keys.commitText("ب", 1) }
        val from = System.nanoTime()
        repeat(20) { keys.commitText("ب", 1) }
        val each = (System.nanoTime() - from) / 20e6
        println("typing in 3000 lines: %.1f ms a letter".format(each))
        assertTrue("$each ms", each < 100)
    }

    private fun rows(v: NoteEditText) = v.layout.let { l -> (0 until l.lineCount).map { "${l.getLineStart(it)} ${l.getLineTop(it)} ${l.getParagraphDirection(it)}" } }

    private fun describe(v: NoteEditText) = v.text.getSpans(0, v.text.length, Any::class.java).mapNotNull {
        val at = "${v.text.getSpanStart(it)}-${v.text.getSpanEnd(it)}"
        when (it) { is LineSpan -> "$at ${it.look}"; is LetterSpan -> "$at ${it.style} ${it.href}"; is AtomSpan -> "$at atom"; else -> null }
    }.sorted().joinToString("\n")

    @Test fun `the name of a note is taken out whole`() {
        val link = """<a href="${noteHref("a")}">عرض السعر</a>"""
        view.noteOf = { LinkedNote(LinkedNote.State.HERE, "ملاحظة") }
        load("<p>راجع $link اليوم</p>")
        view.setSelection(7)
        assertEquals("the cursor stays out of the name", 5, view.selectionStart)
        view.setSelection(14)
        keys.setComposingRegion(9, 14); keys.setComposingText("السفر", 1); check()
        same("<p>راجع $link اليوم</p>")
        keys.finishComposingText(); view.setSelection(14)
        keys.deleteSurroundingText(1, 0); check()
        same("<p>راجع  اليوم</p>")
        assertEquals(5, view.selectionStart)
        view.undo(); check()
        same("<p>راجع $link اليوم</p>")
        view.setSelection(14); type(" الآن")
        same("<p>راجع $link الآن اليوم</p>")
        view.nameLinks { "العرض" }; check()
        same("<p>راجع ${link.replace("عرض السعر", "العرض")} الآن اليوم</p>")
        assertEquals(15, view.selectionStart)
    }
}
