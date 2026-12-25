package io.github.mabdulwahed.notati.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TableTest {
    private val html = """<p dir="auto">قبل</p><table dir="auto"><tbody><tr dir="auto"><th dir="auto"><p dir="auto">المورد</p></th><th dir="auto"><p dir="auto">السعر</p></th></tr>""" +
        """<tr dir="auto"><td dir="auto"><p dir="auto">أ &amp; ب<br dir="auto">ج</p></td><td dir="auto"><p dir="auto"></p></td></tr></tbody></table><p dir="auto">بعد</p>"""

    @Test fun `a table comes back the same, and its words are in the text`() {
        val doc = parseHtml(html)
        assertEquals(listOf(listOf("المورد", "السعر"), listOf("أ & ب\nج", "")), doc.tables.single().rows)
        assertEquals(true, doc.tables.single().header)
        assertEquals(html, doc.write().html)
        assertEquals("قبل\nالمورد\tالسعر\nأ & ب ج\nبعد", doc.write().text)
        assertEquals(doc.write().text, doc.words)
    }

    @Test fun `tables made elsewhere are read`() {
        val doc = parseHtml("<table><thead><tr><th>a</th><th colspan=\"2\"><p>b</p><p>c</p></th></tr></thead><tr><td>1</td><td><b>2</b></td><td>3</td></tr><tr><td>4<table><tr><td>5</td></tr></table></td></tr></table><p>x</p>")
        assertEquals(listOf(listOf("a", "b\nc", ""), listOf("1", "2", "3"), listOf("45", "", "")), doc.tables.single().rows)
        assertEquals("x", doc.textOf(1))
        assertEquals(0, parseHtml("<table></table><p>x</p>").tables.size)
        assertEquals(1, parseHtml("<p>x</p><table><tr><td>cut off").tables.size)
    }

    @Test fun `it is put in, changed and taken out`() {
        val table = Table(newId(), listOf(listOf("a", "b"), listOf("c", "d")))
        val (doc, at) = parseHtml("<p>one</p>").insertTable(table, 3)
        assertEquals("one\n$ATOM\n", doc.text)
        assertEquals(6, at)
        // Letters beside a table go on a line of their own.
        assertEquals(listOf(Kind.PARAGRAPH, Kind.TABLE, Kind.PARAGRAPH, Kind.PARAGRAPH), doc.replace(5, 5, "x").doc.lines.map { it.kind })
        assertEquals(table, doc.replace(4, 4, "x").doc.tables.single())
        assertNull(doc.replace(4, 5, "").doc.lines[1].table)
        fun rows(how: (Table) -> Table) = doc.changeTable(table.id, how).tables.single().rows
        assertEquals(listOf(listOf("a", "b"), listOf("", ""), listOf("c", "d")), rows { it.addRow(1) })
        assertEquals(listOf(listOf("", "a", "b"), listOf("", "c", "d")), rows { it.addColumn(0) })
        assertEquals(listOf(listOf("c", "x")), rows { it.with(1, 1, "x").withoutRow(0) })
        assertEquals(listOf(listOf("a"), listOf("c")), rows { it.withoutColumn(1) })
        assertEquals("one\n", doc.withoutTable(table.id).text)
    }
}
