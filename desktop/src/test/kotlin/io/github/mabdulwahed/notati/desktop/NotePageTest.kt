@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)

package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import io.github.mabdulwahed.notati.text.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Component
import java.io.File

/** The page of a note, with keys and a mouse. Its pictures are kept in build/screens. */
class NotePageTest {
    @get:Rule val folder = TemporaryFolder()
    private class Board : Clip {
        var text: String? = null; var html: String? = null; var pictures = emptyList<ByteArray>()
        override fun put(text: String, html: String) { this.text = text; this.html = html }
        override fun text() = text; override fun html() = html; override fun pictures() = pictures
    }
    private val clip = Board()
    private var scene: ImageComposeScene? = null
    private lateinit var open: Open
    private var time = 0L

    private fun show(html: String?, dark: Boolean = false, width: Int = 1080, height: Int = 800) {
        open = Open(Trial(folder.root), clip)
        if (html != null) { open.editing.load(parseHtml(html)); open.title = TextFieldValue("عنوان") }
        scene = ImageComposeScene(width, height, Density(1f)) { NotePage(open, { emptyList() }, dark) }
        settle()
    }
    @After fun close() { scene?.close() }
    private fun settle() = repeat(4) { time += 20; scene!!.render(time * 1_000_000) }
    private fun picture(name: String) { settle(); File("build/screens").apply { mkdirs() }.resolve("$name.png").writeBytes(scene!!.render(time * 1_000_000).encodeToData()!!.bytes) }

    private val source = object : Component() {}
    private fun type(s: String) {
        for (c in s) {
            val event = java.awt.event.KeyEvent(source, java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, c)
            scene!!.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, c.code, nativeEvent = event))
        }
        settle()
    }
    private fun key(key: Key, ctrl: Boolean = false, shift: Boolean = false, times: Int = 1) = repeat(times) {
        for (way in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene!!.sendKeyEvent(KeyEvent(key, way, isCtrlPressed = ctrl, isShiftPressed = shift))
        settle()
    }

    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap(::all)
    private fun nodes() = scene!!.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) }
    private fun named(name: String) = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(name) == true }
    private fun press(name: String) { click(named(name).boundsInRoot.center); settle() }
    private val body get() = named("نص الملاحظة").boundsInRoot.let { val side = marginOf(it.width.toInt(), Density(1f)).toFloat(); Rect(it.left + side, it.top, it.right - side, it.bottom) }
    private fun placeOf(at: Int) = body.topLeft + pageNow().cursorAt(at).center
    private fun pageNow() = Page.of(open.editing.doc, body.width.toInt(), Light, Density(1f), measurer, open.trial::pictureOf)
    private val measurer by lazy { androidx.compose.ui.text.TextMeasurer(androidx.compose.ui.text.font.createFontFamilyResolver(), Density(1f), androidx.compose.ui.unit.LayoutDirection.Rtl, 0) }
    private fun mouse(way: PointerEventType, at: Offset, down: Boolean, button: PointerButton? = PointerButton.Primary, shift: Boolean = false) =
        scene!!.sendPointerEvent(way, at, timeMillis = time, buttons = PointerButtons(isPrimaryPressed = down && button != PointerButton.Secondary, isSecondaryPressed = down && button == PointerButton.Secondary), button = if (way == PointerEventType.Move) null else button, keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = shift))
    private fun click(at: Offset, times: Int = 1, button: PointerButton = PointerButton.Primary, shift: Boolean = false) {
        repeat(times) { mouse(PointerEventType.Move, at, false); mouse(PointerEventType.Press, at, true, button, shift); time += 30; mouse(PointerEventType.Release, at, false, button, shift); time += 30 }
        settle()
    }
    private fun pause() { time += 1000; settle() }
    private val e get() = open.editing

    @Test fun `typing in Arabic with English and numbers`() {
        show("<p></p>")
        type("اجتماع Notati في 2026 الساعة 9:42")
        assertEquals("اجتماع Notati في 2026 الساعة 9:42", e.doc.text)
        assertEquals(e.doc.text.length, e.cursor)
        // Lam-alef comes as two letters, and an emoji as two halves.
        type(" لا 😀"); assertTrue(e.doc.text.endsWith(" لا 😀")); key(Key.Backspace); assertTrue(e.doc.text.endsWith(" لا "))
        picture("typed")
    }

    @Test fun `each place in mixed text can be clicked`() {
        val text = "اجتماع Notati في 2026، و١٢٣ ريال (Notes) الساعة 9:42"
        show("<p>$text</p><p>This is English مع عربي 12.</p>")
        val page = pageNow()
        for (at in 0..e.doc.text.length) {
            click(placeOf(at)); pause()
            assertEquals("the cursor after a click at $at", page.cursorAt(at).left, page.cursorAt(e.cursor).left, 1.5f)
        }
    }

    @Test fun `a drag over mixed text takes the letters it passed`() {
        val text = "اجتماع Notati في 2026"
        show("<p>$text</p>")
        val page = pageNow(); val word = 7 to 13
        mouse(PointerEventType.Press, placeOf(0), true)
        mouse(PointerEventType.Move, body.topLeft + Offset(page.cursorAt(8).left - 3, page.cursorAt(8).center.y), true)
        mouse(PointerEventType.Release, placeOf(8), false); settle()
        assertEquals(0 to 8, e.start to e.end)
        pause(); click(placeOf(10), 2); assertEquals(word, e.start to e.end); picture("word")
        // Beside the line is its start or its end.
        pause(); click(Offset(body.right + 40, placeOf(0).y)); assertEquals(0, e.cursor); pause(); click(Offset(body.left - 40, placeOf(0).y)); assertEquals(text.length, e.cursor)
    }

    @Test fun `arrows follow the direction of the line`() {
        show("<p>عربي</p><p>abc</p>"); e.select(0); settle()
        key(Key.DirectionLeft); assertEquals(1, e.cursor); key(Key.DirectionRight); assertEquals(0, e.cursor)
        key(Key.DirectionDown); assertEquals(1, e.doc.lineAt(e.cursor)); key(Key.MoveHome); key(Key.DirectionRight); assertEquals(6, e.cursor)
        key(Key.MoveEnd, shift = true); assertEquals(6 to 8, e.start to e.end)
        key(Key.A, ctrl = true); assertEquals(0 to 8, e.start to e.end)
        type("م"); assertEquals("م", e.doc.text); key(Key.Z, ctrl = true); assertEquals("عربي\nabc", e.doc.text)
    }

    @Test fun `up and down stay in their column through a short line`() {
        show("<p>سطر طويل فيه كلمات كثيرة</p><p>أ</p><p>سطر طويل فيه كلمات كثيرة</p>"); e.select(12); settle()
        key(Key.DirectionDown, times = 2); assertEquals(e.doc.startOf(2) + 12, e.cursor); key(Key.DirectionUp, times = 2); assertEquals(12, e.cursor)
    }

    @Test fun `the mouse selects`() {
        show("<p>أهلا بالعالم الجميل</p><p>سطر آخر</p>")
        click(placeOf(8), 2); assertEquals(5 to 12, e.start to e.end)
        pause(); click(placeOf(8), 3); assertEquals(0 to 19, e.start to e.end)
        pause(); click(placeOf(2)); click(placeOf(24), shift = true); assertEquals(2 to 24, e.start to e.end)
        pause(); mouse(PointerEventType.Press, placeOf(1), true); for (at in 1..15) mouse(PointerEventType.Move, placeOf(at), true); mouse(PointerEventType.Release, placeOf(15), false); settle()
        assertEquals(1 to 15, e.anchor to e.cursor)
        picture("selected")
    }

    @Test fun `tasks are ticked and sections fold`() {
        show("<ul data-type=\"taskList\"><li data-checked=\"false\" data-type=\"taskItem\"><p>مهمة</p></li></ul><details open=\"\"><summary>قسم</summary><div data-type=\"detailsContent\"><p>نص</p></div></details>")
        val right = body.right - 17
        click(Offset(right, placeOf(0).y)); assertEquals(true, e.doc.lines[0].item!!.checked)
        click(Offset(right + 4, placeOf(e.doc.startOf(1)).y)); assertTrue(e.doc.isFolded(2))
    }

    @Test fun `buttons keep the keys with the text`() {
        show("<p>نص</p>"); key(Key.A, ctrl = true)
        press("غامق (Ctrl+B)"); assertTrue(e.doc.hasStyle(Style.BOLD, 0, 2))
        press("تنسيقات أخرى"); press("اقتباس"); assertTrue(e.state.quote); picture("format")
        press("تنسيقات أخرى"); type("م"); assertEquals("م", e.doc.text)
        press("مهام"); key(Key.Enter); type("ن"); assertEquals(2, e.doc.lines.count { it.item != null })
        press("عنوان"); press("عنوان كبير"); assertEquals(1, e.state.heading)
    }

    @Test fun `copy, cut and paste`() {
        show("<p>أ <strong>ب</strong> ج</p>"); e.select(2, 5); settle()
        key(Key.C, ctrl = true); assertEquals("ب ج", clip.text)
        key(Key.MoveEnd); key(Key.V, ctrl = true); assertEquals("أ ب جب ج", e.doc.text); assertTrue(e.doc.hasStyle(Style.BOLD, 5, 6))
        key(Key.A, ctrl = true); key(Key.X, ctrl = true); assertEquals("", e.doc.text)
        clip.html = null; clip.text = "سطر\r\nوآخر"; key(Key.V, ctrl = true); assertEquals("سطر\nوآخر", e.doc.text)
        clip.text = null; clip.pictures = listOf(File("src/main/resources/notati.png").readBytes()); key(Key.V, ctrl = true)
        assertEquals(1, e.doc.lines.count { it.kind == Kind.ATTACHMENT }); picture("picture")
        open.save(); assertEquals(e.doc.write().html, Open(Trial(folder.root), clip).editing.doc.write().html)
    }

    @Test fun `the menu of the right button`() {
        show(null); click(placeOf(20), 2); click(placeOf(20), button = PointerButton.Secondary); assertTrue(e.start < e.end); picture("menu")
        press("نسخ"); assertFalse(clip.text.isNullOrEmpty())
    }

    @Test fun `a link is made from the panel`() {
        show("<p>هنا</p>"); key(Key.A, ctrl = true); key(Key.K, ctrl = true); picture("link")
        type("a.co"); key(Key.Enter); assertEquals("https://a.co", e.doc.linkAt(1)?.href)
        type("م"); assertEquals("م", e.doc.text)
    }

    @Test fun `the title and the text pass the cursor to each other`() {
        show("<p>نص</p>"); e.select(0); settle(); key(Key.DirectionUp); type("!"); assertEquals("عنوان!", open.title.text)
        key(Key.Enter); type("م"); assertEquals("منص", e.doc.text)
    }

    @Test fun `the title is there when the note opens, and with the first line`() {
        show(null, height = 420)
        val top = body.top
        assertTrue("$top", top > 57)
        key(Key.MoveEnd, ctrl = true); assertTrue(body.top < top); key(Key.MoveHome, ctrl = true); assertEquals(top, body.top)
    }

    @Test fun `a long note stays quick, and follows the cursor`() {
        show("<p>سطر فيه كلمات بالعربية وEnglish أيضا</p>".repeat(1500))
        key(Key.MoveEnd, ctrl = true); picture("long")
        type("م"); val start = System.nanoTime(); type("سطر آخر من الكلام"); val each = (System.nanoTime() - start) / 17e6
        println("$each ms a letter in 1500 lines"); assertTrue("$each ms a letter", each < 60)
    }

    @Test fun `the sample, light and dark and narrow`() {
        show(null, height = 1100); picture("sample"); close(); show(null, dark = true, height = 1100); picture("sample-dark"); close(); show(null, width = 620); picture("sample-narrow")
    }
}
