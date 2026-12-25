package io.github.mabdulwahed.notati.text

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlTest {
    private val samples: Map<String, Map<String, String>> =
        Json.decodeFromString(javaClass.getResource("/tiptap.json")!!.readText())

    @Test fun `what the web editor wrote comes back the same`() {
        for ((name, sample) in samples) {
            val written = parseHtml(sample.getValue("html")).write()
            assertEquals(name, sample["html"], written.html)
            assertEquals("text of $name", sample["text"], written.text)
        }
    }

    @Test fun `files outside the text keep their place`() {
        for ((name, sample) in samples) {
            val doc = parseHtml(sample.getValue("html")) { false }
            assertFalse(name, doc.lines.any { it.kind == Kind.ATTACHMENT })
            assertEquals(name, sample["html"], doc.write().html)
        }
    }

    @Test fun `older bodies without directions count as the same`() {
        val old = "<p>a</p><ul data-type=\"taskList\"><li data-checked=\"true\" data-type=\"taskItem\"><label><input type=\"checkbox\" checked=\"checked\"><span></span></label><div><p>b</p></div></li></ul>"
        assertTrue(sameHtml(old, parseHtml(old).write().html))
        assertFalse(sameHtml(old, parseHtml(old.replace("true", "false")).write().html))
        assertFalse(sameHtml("<p>a</p>", "<p><strong>a</strong></p>"))
    }

    @Test fun `text that is not in a paragraph gets one`() {
        assertEquals("<p dir=\"auto\">a b</p><p dir=\"auto\">c</p>", parseHtml("a\n b<div>c</div>").write().html)
        assertEquals("<p dir=\"auto\"></p>", parseHtml("").write().html)
    }
}
