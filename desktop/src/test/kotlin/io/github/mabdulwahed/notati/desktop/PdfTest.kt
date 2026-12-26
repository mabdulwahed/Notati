package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.text.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class PdfTest {
    private fun p(s: String) = "<p dir=\"auto\">$s</p>"
    /** On Windows with its own Edge, and elsewhere with any Chrome that the tests were told of. */
    @Test fun `a note becomes a PDF`() {
        val with = printer() ?: File("/opt/pw-browsers/chromium").takeIf { it.exists() }
        assumeTrue("no browser", with != null)
        File("build/screens").mkdirs()
        val picture = File("build/screens/pdf-picture.png").apply { writeBytes(org.jetbrains.skia.Image.makeFromBitmap(org.jetbrains.skia.Bitmap().apply { allocN32Pixels(900, 300); erase(0xff3388aa.toInt()) }).encodeToData()!!.bytes) }
        val body = "<h2 dir=\"auto\">عنوان</h2>" + p("نص <strong>عريض</strong> و<mark>مظلل</mark> مع English in it") + p("Left to right line") + "<ul data-type=\"taskList\"><li data-checked=\"true\" data-type=\"taskItem\"><label><input type=\"checkbox\" checked=\"checked\"><span></span></label><div>${p("انتهت")}</div></li><li data-checked=\"false\" data-type=\"taskItem\"><label><input type=\"checkbox\"><span></span></label><div>${p("باقية")}</div></li></ul>" +
            "<ol>${"<li>${p("بند")}</li>".repeat(3)}</ol><blockquote>${p("اقتباس")}</blockquote><details><summary>قسم مطوي</summary><div data-type=\"detailsContent\">${p("ما في القسم")}</div></details><div dir=\"auto\" data-attachment=\"x&amp;1\"></div>" +
            "<table><tbody><tr><th>البند</th><th>المبلغ</th></tr><tr><td>إيجار</td><td>500</td></tr></tbody></table><pre><code>val x = 1</code></pre>" + p("https://site.example/long/address") + p("<a href=\"notati://note/7\">ملاحظة أخرى</a>")
        fun make(name: String, html: String, look: TextLook = TextLook()) = File("build/screens/$name.pdf").also { makePdf(with!!, "ملاحظة <للتجربة>", parseHtml(html) { true }.write().html, listOf("عقد.pdf"), "الملفات", mapOf("x&1" to picture), look, true, it) }
        val one = make("note", body); assertEquals(1, pagesIn(one)); assertTrue(one.readBytes().decodeToString(0, 5) == "%PDF-")
        assertTrue(pagesIn(make("long", body + p("سطر طويل للملء").repeat(80), TextLook(paired = false))) > 1)
        assertTrue("notati://" !in pageOf("", parseHtml(body) { true }.write().html, emptyList(), "", emptyMap(), TextLook(), true, false))
    }
}

/** What Windows answers of itself, where these run on it. */
class HelloTest {
    @Test fun `Windows Hello can be asked whether it is there`() { assumeTrue(onWindows); val state = WindowsHello.state(); println("Windows Hello: $state"); assertTrue("$state", state in 0..4) }
}
