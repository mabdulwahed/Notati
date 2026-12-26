package io.github.mabdulwahed.notati.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class EditTest {
    private fun doc(html: String) = parseHtml(html)
    /** The HTML without what is the same everywhere. */
    private fun Doc.short() = write().html.replace(" dir=\"auto\"", "").replace(" target=\"_blank\" rel=\"noopener noreferrer nofollow\"", "")
        .replace(Regex("<label>.*?</label><div>"), "").replace("</div></li>", "</li>").replace(" data-type=\"taskItem\"", "").replace(" data-type=\"taskList\"", " tasks")
    private fun task(done: Boolean, text: String) = "<li data-checked=\"$done\" data-type=\"taskItem\"><p>$text</p></li>"
    private fun tasks(vararg items: String) = "<ul data-type=\"taskList\">${items.joinToString("")}</ul>"

    @Test fun `a picture is taken out with its line`() {
        fun without(html: String) = parseHtml(html).withoutPicture("p").write().html
        assertTrue(sameHtml("<p>قبل</p><p>بعد <strong>عريض</strong></p>", without("""<p>قبل</p><div data-attachment="p"></div><p>بعد <strong>عريض</strong></p>""")))
        assertEquals("", parseHtml("""<div data-attachment="p"></div>""").withoutPicture("p").text)
        assertTrue(sameHtml("<ul><li><p>أول</p></li><li><p>ثان</p></li></ul>", without("""<ul><li><p>أول</p><div data-attachment="p"></div></li><li><p>ثان</p></li></ul>""")))
    }

    @Test fun `typing keeps styles`() {
        val d = doc("<p>a<strong>bc</strong>d</p>")
        assertEquals("<p>a<strong>bxc</strong>d</p>", d.replace(2, 2, "x").doc.short())
        assertEquals("<p>a<strong>bcx</strong>d</p>", d.replace(3, 3, "x").doc.short())
        assertEquals("<p>ax<strong>bc</strong>d</p>", d.replace(1, 1, "x").doc.short())
        assertEquals("<p>a<strong>bc</strong>xd</p>", d.replace(3, 3, "x", emptySet()).doc.short())
        assertEquals("<p>a<strong>xyz</strong>d</p>", d.replace(1, 3, "xyz").doc.short())
        assertEquals("<p><em>x</em>a<strong>bc</strong>d</p>", d.replace(0, 0, "x", setOf(Style.ITALIC)).doc.short())
        assertEquals("<p>ad</p>", d.replace(1, 3, "").doc.short())
    }

    @Test fun `a link ends where it is typed after`() {
        val d = doc("<p><a href=\"https://a.co\">a</a></p>")
        assertEquals("<p><a href=\"https://a.co\">a</a>b</p>", d.replace(1, 1, "b").doc.short())
        val typed = doc("<p>انظر https://a.co/x).</p>")
        assertEquals("<p>انظر <a href=\"https://a.co/x\">https://a.co/x</a>).</p>", typed.linkBefore(typed.text.length).short())
    }

    @Test fun `enter splits paragraphs and items`() {
        assertEquals("<p>a</p><p>b</p>", doc("<p>ab</p>").enter(1).doc.short())
        assertEquals("<h1>a</h1><p>b</p>", doc("<h1>ab</h1>").enter(1).doc.short())
        assertEquals("<p></p><h1>ab</h1>", doc("<h1>ab</h1>").enter(0).doc.short())
        val list = doc("<ul><li><p>a</p></li><li><p>b</p></li></ul>").enter(1)
        assertEquals("<ul><li><p>a</p></li><li><p></p></li><li><p>b</p></li></ul>", list.doc.short())
        assertEquals("<ul><li><p>a</p></li></ul><p></p><ul><li><p>b</p></li></ul>", list.doc.enter(list.start).doc.short())
        assertEquals("<ul tasks><li data-checked=\"true\"><p>a</p></li><li data-checked=\"false\"><p></p></li></ul>", doc(tasks(task(true, "a"))).enter(1).doc.short())
        assertEquals("<blockquote><p>a</p></blockquote><p></p>", doc("<blockquote><p>a</p><p></p></blockquote>").enter(2).doc.short())
        assertEquals("<pre><code>a\n</code></pre>", doc("<pre><code>a</code></pre>").enter(1).doc.short())
        assertEquals("<pre><code>a</code></pre><p></p>", doc("<pre><code>a\n</code></pre>").enter(2).doc.short())
    }

    @Test fun `enter in a nested list goes out one level at a time`() {
        val d = doc("<ul><li><p>a</p><ul><li><p>b</p></li><li><p></p></li></ul></li></ul>")
        val once = d.enter(4)
        assertEquals("<ul><li><p>a</p><ul><li><p>b</p></li></ul></li><li><p></p></li></ul>", once.doc.short())
        assertEquals("<ul><li><p>a</p><ul><li><p>b</p></li></ul></li></ul><p></p>", once.doc.enter(4).doc.short())
    }

    @Test fun `enter in a section title goes inside it`() {
        val d = doc("<details><summary>t</summary><div data-type=\"detailsContent\"><p></p></div></details>")
        assertEquals("<details open=\"\"><summary>t</summary><div data-type=\"detailsContent\"><p></p></div></details>", d.enter(1).doc.short())
        assertEquals(2, d.enter(1).start)
        val full = d.replace(2, 2, "x").doc
        assertEquals("<details open=\"\"><summary>t</summary><div data-type=\"detailsContent\"><p></p><p>x</p></div></details>", full.enter(1).doc.short())
        val end = full.enter(3).doc
        assertEquals("<details><summary>t</summary><div data-type=\"detailsContent\"><p>x</p></div></details><p></p>", end.enter(4).doc.short())
    }

    @Test fun `backspace takes the bullet before it joins lines`() {
        val d = doc("<p>a</p><ul><li><p>b</p></li></ul>")
        assertEquals("<p>a</p><p>b</p>", d.backspace(2)!!.doc.short())
        assertNull(d.backspace(2)!!.doc.backspace(2))
        assertNull(d.backspace(3))
        assertEquals("<p>a</p>", doc("<h1>a</h1>").backspace(0)!!.doc.short())
        assertEquals("<p>ab</p>", doc("<p>a</p><p>b</p>").replace(1, 2, "").doc.short())
    }

    @Test fun `pictures keep a line of their own`() {
        val pic = "<div data-attachment=\"p\"></div>"
        val d = doc("<p>a</p>$pic<p>b</p>")
        assertEquals("<p>a</p>$pic<p>x</p><p>b</p>", d.replace(3, 3, "x").doc.short())
        assertEquals("<p>a</p><p>x</p>$pic<p>b</p>", d.replace(2, 2, "x").doc.short())
        assertEquals("<p>a</p>$pic<p>b</p>", d.replace(1, 2, "").doc.short())
        assertEquals("<p>a</p>$pic<p>b</p>", d.replace(3, 4, "").doc.short())
        assertEquals("$pic<p>b</p>", doc("<p></p>$pic<p>b</p>").replace(0, 1, "").doc.short())
        assertEquals("<p>a</p><p></p><p>b</p>", d.replace(2, 3, "").doc.short())
        assertEquals("<p>a</p><p></p>$pic<p>b</p>", d.enter(2).doc.short())
        val put = doc("<p>a</p><p></p>").insertPictures(listOf("p"), 2)
        assertEquals("<p>a</p>$pic<p></p>", put.doc.short())
        assertEquals(4, put.start)
        assertEquals("<ul><li><p>a</p>$pic<p></p></li></ul>", doc("<ul><li><p>a</p></li></ul>").insertPictures(listOf("p"), 1).doc.short())
    }

    @Test fun `lists turn on, off and into each other`() {
        val d = doc("<p>a</p><p>b</p>")
        val on = d.toggleList(ListKind.TASKS, 0, 3)
        assertEquals("<ul tasks><li data-checked=\"false\"><p>a</p></li><li data-checked=\"false\"><p>b</p></li></ul>", on.short())
        assertEquals("<ol><li><p>a</p></li><li><p>b</p></li></ol>", on.toggleList(ListKind.NUMBERS, 0, 0).short())
        assertEquals("<p>a</p><p>b</p>", on.toggleList(ListKind.TASKS, 0, 3).short())
        assertEquals("<ul><li><p>a</p></li><li><p>b</p></li></ul>", d.toggleList(ListKind.BULLETS, 0, 0).toggleList(ListKind.BULLETS, 2, 2).short())
        assertEquals("<ul><li><p>a</p></li><li><p>b</p></li></ul>", d.toggleList(ListKind.BULLETS, 2, 2).toggleList(ListKind.BULLETS, 0, 0).short())
        assertEquals("<ul><li><p>a<br>b</p></li></ul>", doc("<p>a<br>b</p>").toggleList(ListKind.BULLETS, 0, 0).short())
        assertEquals(listOf(1, 2), doc("<ol><li><p>a</p><p>x</p></li><li><p>b</p></li></ol>").let { listOf(it.number(0), it.number(2)) })
    }

    @Test fun `done tasks go last`() {
        val d = doc(tasks(task(false, "a"), task(false, "<strong>b</strong>"), task(true, "c")))
        val done = d.toggleTask(0)
        assertEquals("<ul tasks><li data-checked=\"false\"><p><strong>b</strong></p></li><li data-checked=\"true\"><p>c</p></li><li data-checked=\"true\"><p>a</p></li></ul>", done.short())
        assertEquals("<ul tasks><li data-checked=\"false\"><p><strong>b</strong></p></li><li data-checked=\"false\"><p>a</p></li><li data-checked=\"true\"><p>c</p></li></ul>", done.toggleTask(2).short())
    }

    @Test fun `quotes, code and sections`() {
        val d = doc("<p>a</p><p><strong>b</strong></p>")
        assertEquals("<blockquote><p>a</p><p><strong>b</strong></p></blockquote>", d.toggleQuote(0, 3).short())
        assertEquals("<p>a</p><p><strong>b</strong></p>", d.toggleQuote(0, 3).toggleQuote(0, 3).short())
        assertEquals("<pre><code>a\nb</code></pre>", d.toggleCode(0, 3).short())
        assertEquals("<p>a</p><p>b</p>", d.toggleCode(0, 3).toggleCode(0, 0).short())
        val s = d.addSection(2, 2)
        assertEquals("<p>a</p><details open=\"\"><summary></summary><div data-type=\"detailsContent\"><p><strong>b</strong></p></div></details>", s.doc.short())
        assertEquals("<p>a</p><p></p><p><strong>b</strong></p>", s.doc.unsetSection(1).short())
        assertEquals("<h2>a</h2>", doc("<ul><li><p>a</p></li></ul>").setHeading(2, 0, 0).short())
        assertEquals("<p style=\"text-align: center;\">a</p>", doc("<p>a</p>").setAlign("center", 0, 0).short())
    }

    /** Thousands of random edits. What they leave must be read back the same. The samples stay in build/fuzz.json, to compare with the web editor. */
    @Test fun `any row of edits leaves a sound note`() {
        val r = Random(7)
        val start = "<p>one <strong>two</strong></p><ul><li><p>three</p><ul><li><p>four</p></li></ul></li></ul>" + tasks(task(false, "five"), task(true, "six")) +
            "<div data-attachment=\"p\"></div><blockquote><p>seven<br>eight</p></blockquote><details open><summary>s</summary><div data-type=\"detailsContent\"><p>nine</p></div></details><pre><code>x\ny</code></pre><hr><h2>ten</h2>"
        val samples = mutableListOf<String>()
        repeat(600) { round ->
            var d = doc(start)
            val log = mutableListOf<String>()
            repeat(40) {
                val a = r.nextInt(d.text.length + 1)
                val b = minOf(d.text.length, a + if (r.nextInt(3) == 0) r.nextInt(12) else 0)
                val op = r.nextInt(18)
                log += "$op($a,$b)"
                try {
                    d = when (op) {
                        0, 1 -> d.replace(a, b, "ab").doc
                        2 -> d.replace(a, b, "x\ny", setOf(Style.ITALIC)).doc
                        3, 4 -> d.enter(a).doc
                        5 -> if (a > 0) (d.backspace(a) ?: d.replace(a - 1, a, "")).doc else d
                        6 -> d.replace(a, b, "").doc
                        7 -> d.toggleList(ListKind.entries[r.nextInt(3)], a, b)
                        8 -> d.setHeading(r.nextInt(3), a, b)
                        9 -> d.toggleQuote(a, b)
                        10 -> d.toggleCode(a, b)
                        11 -> d.addSection(a, b).doc
                        12 -> d.unsetSection(d.lineAt(a))
                        13 -> d.toggleTask(d.lineAt(a))
                        14 -> d.insertPictures(listOf("n$it"), a).doc
                        15 -> d.setStyle(Style.entries[1 + r.nextInt(6)], a, b, r.nextBoolean())
                        16 -> d.setAlign("center", a, b)
                        else -> if (r.nextInt(4) == 0) d.clearFormat(a, b) else d
                    }
                    for ((i, l) in d.lines.withIndex()) assertEquals(l.isAtom, d.textOf(i).contains(ATOM).also { has -> if (has) assertEquals(1, d.textOf(i).length) })
                    assertTrue(d.marks.all { it.start < it.end && it.end <= d.text.length })
                    val html = d.write().html
                    assertEquals(html, parseHtml(html).write().html)
                } catch (e: Throwable) { throw AssertionError("round $round: $log", e) }
            }
            samples += d.write().html
        }
        File("build/fuzz.json").apply { parentFile.mkdirs() }.writeText(kotlinx.serialization.json.Json.encodeToString(samples))
    }

    private fun to(id: String, name: String) = "<a href=\"${noteHref(id)}\">$name</a>"

    @Test fun `links to notes take the names those have now`() {
        val d = doc("<p>راجع <strong>${to("a", "العرض")}</strong> ثم ${to("b", "الخطة")} و<em>اتصل</em></p>")
        val named = d.nameLinks { if (it == "a") "عرض السعر\nالجديد" else null }
        assertEquals("<p>راجع ${to("a", "<strong>عرض السعر الجديد</strong>")} ثم ${to("b", "الخطة")} و<em>اتصل</em></p>", named.short())
        assertEquals(d, d.nameLinks { null })
        assertTrue(linksAreFree(named))
    }
    private fun linksAreFree(d: Doc) = d.bareLinks.isEmpty()

    @Test fun `a link to a note is set off from the words beside it`() {
        fun put(html: String, at: Int) = doc(html).insertNoteLink("a", "العرض", at).let { it.doc.short() to it.start }
        assertEquals("<p>راجع ${to("a", "العرض")} اليوم</p>" to 10, put("<p>راجع اليوم</p>", 4))
        assertEquals("<p>راجع ${to("a", "العرض")} </p>" to 11, put("<p>راجع </p>", 5))
        assertEquals("<p>${to("a", "العرض")} </p>" to 6, put("<p></p>", 0))
        val alone = doc("<p></p>").insertNoteLink("a", "العرض", 0).doc
        assertEquals("shown as a card", "a", alone.cardOf(0)?.noteId)
        assertEquals("<p>العرض </p>", alone.withoutLink(alone.noteLinks[0], 0, 0).doc.short())
        assertEquals("<p>${to("b", "الخطة")} </p>", alone.relink(alone.noteLinks[0], "b", "الخطة").short())
    }

    @Test fun `what is around a link says why it is there`() {
        assertEquals("قبل الاعتماد راجع العرض مع المورد" to (18..22), doc("<p>سطر</p><p>قبل الاعتماد راجع ${to("a", "العرض")} مع المورد</p>").aroundLink("a"))
        assertNull(doc("<p>${to("a", "العرض")} </p>").aroundLink("a"))
        val far = doc("<p>${"كلمة ".repeat(30)}${to("a", "العرض")}</p>").aroundLink("a")!!
        assertEquals("العرض", far.first.substring(far.second))
        assertTrue(far.first.startsWith("… كلمة"))
    }
}
