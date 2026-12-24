package io.github.mabdulwahed.notati

import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun zip(vararg files: Pair<String, String>) = folder.newFile().also { f ->
        ZipOutputStream(f.outputStream()).use { z -> for ((name, text) in files) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() } }
    }

    private val backup = """{"app":"notati","format":1,"notes":[
        {"id":"a","title":"أولى","body":"<p dir=\"auto\">نص</p><div data-attachment=\"p1\"></div>","text":"نص","pinned":true,"quick":true,"attachments":[{"id":"f1","name":"a/b.pdf","type":"file","mime":"application/pdf","size":3}],"updatedAt":"2026-12-24T10:00:00.000Z"},
        {"id":"b","title":"","body":"","text":"","attachments":[]},
        {"id":"c","title":"غريبة","body":"<p>نص</p><table><tr><td>خانة</td></tr></table><p><sub>x</sub></p>","text":"","attachments":[]}],"folders":[],"labels":[]}"""

    @Test fun `a backup is opened with its files, and unknown fields are kept`() {
        val home = folder.newFolder()
        val store = Store(home)
        val result = store.import(zip("notati.json" to backup, "files/f1/a_b.pdf" to "pdf"))
        assertEquals(listOf("غريبة"), result.different)
        assertEquals(3, result.notes); assertEquals(1, result.files)
        val note = store.notes.first { it.id == "a" }
        assertEquals("pdf", store.fileOf(note.attachments[0]).readText())
        store.save(note.with("title" to JsonPrimitive("جديد")))
        val file = File(home, "notes.json")
        val until = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < until && !(file.exists() && "جديد" in file.readText())) Thread.sleep(20)
        val again = Store(home).notes.first { it.id == "a" }
        assertEquals("جديد", again.title)
        assertEquals(true, again.json["quick"]!!.jsonPrimitive.boolean)
    }

    @Test fun `another file is not taken for a backup`() {
        val store = Store(folder.newFolder())
        for (bad in listOf(folder.newFile().apply { writeText("hello") }, zip("x.txt" to "x"), zip("notati.json" to "{}"), zip("notati.json" to "not json")))
            assertThrows(NotABackup::class.java) { store.import(bad) }
        assertTrue(store.notes.isEmpty())
    }

    @Test fun `a file name cannot leave its folder`() {
        val store = Store(folder.root)
        val file = store.fileOf(Attachment(buildJsonObject { put("id", "x"); put("name", "../../evil") }))
        assertTrue(file.canonicalPath.startsWith(File(folder.root, "files/x").canonicalPath))
    }
}
