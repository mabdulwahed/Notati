package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.text.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class EditingTest {
    private var time = 0L
    private fun editing(html: String) = Editing(parseHtml(html)) { time }
    private fun Editing.html() = doc.write().html.replace(" dir=\"auto\"", "").replace(" target=\"_blank\" rel=\"noopener noreferrer nofollow\"", "")
        .replace(Regex("<label>.*?</label><div>"), "").replace("</div></li>", "</li>").replace(" data-type=\"taskItem\"", "").replace(" data-type=\"taskList\"", " tasks")
    private fun Editing.write(s: String) = s.forEach { type(it.toString()) }

    @Test fun `letters are undone a word at a time`() {
        val e = editing("<p></p>")
        e.write("أهلا بك")
        assertEquals("أهلا بك", e.doc.text)
        e.undo(); assertEquals("أهلا", e.doc.text.trim())
        e.redo(); assertEquals("أهلا بك", e.doc.text); assertEquals(7, e.cursor)
        time += 5000; e.write("م"); e.undo(); assertEquals("أهلا بك", e.doc.text)
    }

    @Test fun `a style chosen before typing is for the next letters`() {
        val e = editing("<p>نص </p>"); e.select(3)
        e.toggle(Style.BOLD); e.write("غا"); e.toggle(Style.BOLD); e.write("م")
        assertEquals("<p>نص <strong>غا</strong>م</p>", e.html())
    }

    @Test fun `arrows skip a closed section`() {
        val e = editing("<p>قبل</p><details><summary>عنوان</summary><div data-type=\"detailsContent\"><p>مخفي</p></div></details><p>بعد</p>")
        val title = e.doc.endOf(1)
        assertEquals(e.doc.startOf(3), e.next(title)); assertEquals(title, e.previous(e.doc.startOf(3)))
        e.select(e.doc.startOf(2) + 2); assertEquals(title, e.cursor)
        e.delete(); assertTrue("مخفي" in e.doc.text)
    }

    @Test fun `an emoji goes whole and a mark by itself`() {
        val family = "👨‍👩‍👧"
        val e = editing("<p>أ$family</p>"); e.select(e.doc.text.length); e.backspace()
        assertEquals("أ", e.doc.text)
        val m = editing("<p>دَ</p>"); m.select(2); assertEquals(0, m.previous(2)); m.backspace()
        assertEquals("د", m.doc.text)
    }

    @Test fun `backspace selects a picture before it deletes it`() {
        val e = editing("<p>قبل</p><div data-attachment=\"p\"></div><p>بعد</p>")
        e.select(e.doc.startOf(2)); e.backspace()
        assertEquals(1, e.atom); e.backspace()
        assertEquals("<p>قبل</p><p>بعد</p>", e.html()); assertEquals(3, e.cursor)
        e.undo(); assertTrue("data-attachment" in e.html())
    }

    @Test fun `tab moves an item under the one before it and back`() {
        val e = editing("<ul><li><p>أ</p></li><li><p>ب</p></li><li><p>ج</p></li></ul>")
        e.select(0); assertTrue(e.indent(false)); assertEquals("<ul><li><p>أ</p></li><li><p>ب</p></li><li><p>ج</p></li></ul>", e.html())
        e.select(2); e.indent(false); e.select(4); e.indent(false)
        assertEquals("<ul><li><p>أ</p><ul><li><p>ب</p></li><li><p>ج</p></li></ul></li></ul>", e.html())
        e.indent(true); assertEquals("<ul><li><p>أ</p><ul><li><p>ب</p></li></ul></li><li><p>ج</p></li></ul>", e.html())
        assertFalse(editing("<p>أ</p>").indent(false))
    }

    @Test fun `shift and enter stay in the paragraph`() {
        val e = editing("<ul><li><p>أول ثان</p></li></ul>"); e.select(4); e.lineBreak()
        assertEquals("<ul><li><p>أول <br>ثان</p></li></ul>", e.html())
        val p = editing("<p>أ<strong>ب</strong></p>"); p.select(2); p.lineBreak(); p.write("ج")
        assertEquals(2, p.doc.lines.size); assertTrue(p.html(), p.html().contains("<br>"))
    }

    @Test fun `an input method changes its letters until they are final`() {
        val e = editing("<p>ab</p>"); e.select(1)
        e.compose("n"); e.compose("ni"); assertEquals("anib", e.doc.text); assertEquals(1..3, e.composing)
        e.type("你"); assertEquals("a你b", e.doc.text); assertNull(e.composing); assertEquals(2, e.cursor)
        e.undo(); assertEquals("ab", e.doc.text)
    }

    @Test fun `links are made, changed and taken off`() {
        val e = editing("<p>انظر هنا</p>"); e.select(5, 8); e.link("example.com")
        assertEquals("<p>انظر <a href=\"https://example.com\">هنا</a></p>", e.html())
        e.select(6); e.link("https://b.co"); assertTrue("b.co" in e.html()); e.link(""); assertEquals("<p>انظر هنا</p>", e.html())
        e.select(8); e.link("a.co"); assertTrue(e.html(), e.html().endsWith("هنا<a href=\"https://a.co\">a.co</a></p>"))
    }

    @Test fun `words are found by their letters`() {
        val e = editing("<p>أهلاً، world 2026</p>")
        assertEquals(0..5, e.wordAt(2)); assertEquals(7..12, e.wordAt(9)); assertEquals(7, e.nextWord(0)); assertEquals(7, e.previousWord(12))
    }

    @Test fun `any edits leave a note that reads the same again`() {
        val pieces = listOf("<p>نص <strong>عريض</strong></p>", "<ul><li><p>أ</p></li><li><p>ب</p></li></ul><p>ج</p>", "<h2>عنوان</h2>", "<table><tbody><tr><td><p>خلية</p></td></tr></tbody></table>", "<p>a</p><div data-attachment=\"p\"></div>", "<pre><code>x\ny</code></pre>", "<blockquote><p>ق</p></blockquote>").map { parseHtml(it) }
        for (seed in 0 until 150) {
            val r = Random(seed)
            val e = Editing(parseHtml(SAMPLE)) { time += 300; time }
            repeat(60) { n ->
                val before = e.doc
                val size = e.doc.text.length
                val what = r.nextInt(17)
                if (r.nextInt(3) == 0) e.select(r.nextInt(size + 1), r.nextInt(size + 1)) else if (r.nextInt(2) == 0) e.select(r.nextInt(size + 1))
                try {
                    when (what) {
                        0 -> e.type("م"); 1 -> e.type(" "); 2 -> e.enter(); 3 -> e.lineBreak(); 4 -> e.backspace(); 5 -> e.delete(); 6 -> e.backspace(true); 7 -> e.delete(true)
                        8 -> e.toggle(Style.entries[1 + r.nextInt(6)]); 9 -> e.indent(r.nextBoolean()); 10 -> e.change { d, a, b -> d.toggleList(ListKind.entries[r.nextInt(3)], a, b) }
                        11 -> e.insert(pieces[r.nextInt(pieces.size)]); 12 -> e.type("سطر\nوسطر"); 13 -> e.undo(); 14 -> e.redo(); 15 -> e.moveTo(e.next(e.cursor), true)
                        16 -> if (e.start < e.end) { val p = e.doc.piece(e.start, e.end); e.insert(readPasted(p.write().html) { true }) }
                    }
                    val html = e.doc.write().html
                    assertTrue("cursor", e.cursor in 0..e.doc.text.length && e.anchor in 0..e.doc.text.length)
                    assertFalse("cursor in a closed section", e.doc.isFolded(e.doc.lineAt(e.cursor)))
                    // HTML keeps one of several spaces, on Android as here.
                    assertEquals(html.replace(Regex(" +"), " "), parseHtml(html).write().html.replace(Regex(" +"), " "))
                } catch (x: Throwable) { throw AssertionError("seed $seed, step $n, edit $what, before: ${before.write().html} at ${e.start}..${e.end}", x) }
            }
        }
    }
}
