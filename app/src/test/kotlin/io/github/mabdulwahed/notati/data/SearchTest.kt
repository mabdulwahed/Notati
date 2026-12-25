package io.github.mabdulwahed.notati.data

import org.junit.Assert.*
import org.junit.Test

class SearchTest {
    private fun marked(text: String, query: String) = findRanges(text, searchWords(query)).map { text.substring(it) }

    @Test fun `ways of writing the same word are equal`() {
        assertEquals(normalize("احمد"), normalize("أَحْمَد"))
        assertEquals(normalize("مدرسه"), normalize("مدرســة"))
        assertEquals(normalize("علي 35"), normalize("على ٣٥"))
        assertEquals("cafe", normalize("Café"))
    }

    @Test fun `words are found in the text as it is written`() {
        assertEquals(listOf("أَحْمَد"), marked("قال أَحْمَد نعم", "احمد").map { it.trim() })
        assertEquals(listOf("ﷲ"), marked("بسم ﷲ", "الله"))
        assertEquals(listOf("abcd"), marked("xabcd", "ab cd"))
        assertEquals(emptyList<String>(), marked("نص", ""))
        assertEquals(listOf("b"), marked("😀 b", "b"))
    }

    private fun task(done: Boolean, text: String) = """<li data-type="taskItem" data-checked="$done"><div><p>$text</p></div></li>"""

    @Test fun `a list shows the title, text and tasks of a note`() {
        val body = """<p>أول</p><ul data-type="taskList">${task(false, "س")}${task(true, "ص")}</ul><p>آخر</p>"""
        val note = Note(title = "عنوان", body = body, text = "أول\nس\nص\nآخر")
        assertEquals(Contents("عنوان", "أول آخر", listOf(Task(false, "س", 1), Task(true, "ص", 2))), contentsOf(note))
        assertEquals("أول", contentsOf(note.copy(title = "")).title)
        assertEquals("ص", contentsOf(note, listOf("ص")).tasks[0].text)
        val only = Note(body = """<ul data-type="taskList">${task(false, "س")}</ul>""", text = "س")
        assertEquals(Contents("س", "", emptyList()), contentsOf(only))
        val long = contentsOf(Note(title = "ع", text = "كلمة ".repeat(50) + "هدف"), listOf("هدف")).text
        assertTrue(long, long.startsWith("… ") && long.endsWith("هدف") && long.length < 40)
    }

    @Test fun `folders are a tree`() {
        val folders = listOf(Folder("b", "ب"), Folder("a", "أ"), Folder("c", "ج", "b"), Folder("d", "د", "c"), Folder("z", "ي", "gone"))
        assertEquals("a0 b0 c1 d2 z0", flatten(folders).joinToString(" ") { it.folder.id + it.depth })
        assertEquals("a b z", flatten(folders, setOf("b")).joinToString(" ") { it.folder.id })
        assertEquals(listOf("b", "c"), ancestors("d", folders).map { it.id })
    }

    @Test fun `a folder can go anywhere but into itself, and two in one another are not lost`() {
        val folders = listOf(Folder("a", "a"), Folder("b", "b", "a"), Folder("c", "c", "b"), Folder("d", "d"))
        assertEquals("a d", roomFor(folders[1], folders).joinToString(" ") { it.folder.id })
        val round = listOf(Folder("a", "a", "b"), Folder("b", "b", "a"), Folder("c", "c", "b"))
        assertEquals("a0 b0 c1", flatten(round).joinToString(" ") { it.folder.id + it.depth })
    }

    @Test fun `Arabic words that a PDF gives backwards are found and shown the right way`() {
        // As pdfium reads a page that Chrome made
        val page = "اً عم الضمان لمدة نيتنس ديروت بيكرتو ةخضملا ةسطاغلا بقدرة 15 ناصح"
        val att = Attachment(kotlinx.serialization.json.buildJsonObject { })
        fun around(query: String) = pdfHit(att, listOf(PdfPage("شيء آخر"), PdfPage(page)), searchWords(query))
        assertEquals(2, around("المضخة")!!.page)
        assertTrue(around("توريد مضخه")!!.around, "توريد" in around("توريد مضخه")!!.around && "المضخة الغاطسة بقدرة 15" in around("توريد مضخه")!!.around)
        assertEquals(null, around("غواصة"))
        assertEquals("الضمان لمدة", turned("الضمان لمدة"))
    }
}
