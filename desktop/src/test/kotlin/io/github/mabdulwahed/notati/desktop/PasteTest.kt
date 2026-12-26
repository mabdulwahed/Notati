package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.text.*
import org.junit.Assert.*
import org.junit.Test

class PasteTest {
    private fun Doc.short() = write().html.replace(" dir=\"auto\"", "").replace(" target=\"_blank\" rel=\"noopener noreferrer nofollow\"", "")
        .replace(Regex("<label>.*?</label><div>"), "").replace("</div></li>", "</li>").replace(" data-type=\"taskItem\"", "").replace(" data-type=\"taskList\"", " tasks")
    private fun into(html: String, at: Int, piece: String, end: Int = at) = parseHtml(html).insertDoc(at, end, readPasted(piece))

    @Test fun `words join the line they are pasted in`() {
        val out = into("<p>أول آخر</p>", 4, "<b>وسط</b> ")
        assertEquals("<p>أول <strong>وسط</strong> آخر</p>", out.doc.short()); assertEquals(8, out.start)
        assertEquals("<p><strong>أ</strong>س<strong>ب</strong></p>", into("<p><strong>أب</strong></p>", 1, "س").doc.short())
    }

    @Test fun `paragraphs split the line they are pasted in`() {
        val out = into("<p>أول آخر</p>", 4, "<p>س</p><p>ص</p>")
        assertEquals("<p>أول س</p><p>صآخر</p>", out.doc.short()); assertEquals(7, out.start)
    }

    @Test fun `a list keeps its items`() {
        assertEquals("<p>قبل</p><ul><li><p>أ</p></li><li><p>ب</p></li></ul>", into("<p>قبل</p><p></p>", 4, "<ul><li>أ</li><li>ب</li></ul>").doc.short())
        assertEquals("<p>قبل</p><ul><li><p>أ</p></li></ul>", into("<p>قبل</p>", 3, "<ul><li>أ</li></ul>").doc.short().replace("<p>قبلأ</p>", "<p>قبل</p><ul><li><p>أ</p></li></ul>"))
    }

    @Test fun `a table and a picture have lines of their own`() {
        val table = into("<p>أب</p>", 1, "<table><tr><td>١</td><td>٢</td></tr></table>")
        assertEquals("<p>أ</p><table><tbody><tr><td><p>١</p></td><td><p>٢</p></td></tr></tbody></table><p>ب</p>", table.doc.short())
        assertEquals("ب", table.doc.text.substring(table.start))
    }

    @Test fun `what Word puts on the clipboard`() {
        val word = """<html xmlns:o="urn:schemas-microsoft-com:office:office"><head><style><!-- p.MsoNormal {margin:0} --></style></head><body lang=EN-US><!--StartFragment-->
            <h1 dir=RTL style='text-align:right'><span lang=AR-SA style='font-size:16.0pt'>عنوان<o:p></o:p></span></h1>
            <p class=MsoNormal dir=RTL style='text-align:right'><b><span lang=AR-SA>غامق</span></b><span lang=AR-SA> ثم <u>خط</u> و<span style='background:yellow;mso-highlight:yellow'>مظلل</span><o:p></o:p></span></p>
            <p class=MsoListParagraphCxSpFirst dir=RTL style='text-indent:-.25in;mso-list:l0 level1 lfo1'><![if !supportLists]><span style='font-family:Symbol'><span style='mso-list:Ignore'>·<span style='font:7.0pt "Times New Roman"'>&nbsp;&nbsp;&nbsp; </span></span></span><![endif]><span lang=AR-SA>أول<o:p></o:p></span></p>
            <p class=MsoListParagraphCxSpMiddle dir=RTL style='mso-list:l0 level2 lfo1'><![if !supportLists]><span>o<span>&nbsp; </span></span><![endif]>فرع<o:p></o:p></p>
            <p class=MsoListParagraphCxSpLast dir=RTL style='mso-list:l0 level1 lfo1'><![if !supportLists]><span>·<span>&nbsp; </span></span><![endif]>ثان<o:p></o:p></p>
            <p class=MsoListParagraph style='mso-list:l1 level1 lfo2'><![if !supportLists]><span>1.<span>&nbsp; </span></span><![endif]>رقم<o:p></o:p></p>
            <!--EndFragment--></body></html>"""
        assertEquals(
            "<h1>عنوان</h1><p><strong>غامق</strong> ثم <u>خط</u> و<mark>مظلل</mark></p><ul><li><p>أول</p><ul><li><p>فرع</p></li></ul></li><li><p>ثان</p></li></ul><ol><li><p>رقم</p></li></ol>",
            readPasted(word).short(),
        )
    }

    @Test fun `what Google Docs puts on the clipboard`() {
        val docs = """<meta charset='utf-8'><b style="font-weight:normal;" id="docs-internal-guid-1"><p dir="rtl"><span style="font-weight:400;">عادي </span><span style="font-weight:700;font-style:italic">غامق</span></p></b>"""
        assertEquals("<p>عادي <strong><em>غامق</em></strong></p>", readPasted(docs).short())
    }

    @Test fun `nothing runs and nothing points inside another page`() {
        assertEquals("<p>أ ب</p>", readPasted("<script>x()</script><p><a href=\"#top\">أ</a> <a href=\"javascript:x()\">ب</a><img src=x onerror=y></p>").short())
        assertEquals("", readPasted("<div data-attachment=\"other\"></div>").text)
    }

    @Test fun `a copied part of a note is pasted as it was`() {
        val doc = parseHtml(SAMPLE)
        val again = readPasted(doc.piece(0, doc.text.length).write().html)
        assertEquals(doc.short(), again.short())
        assertEquals("<p>ملاحظة</p>", doc.piece(4, 10).short())
        assertTrue(readPasted("<div><span style=\"color:red\">let x = 1</span></div>").isPlain)
    }
}
