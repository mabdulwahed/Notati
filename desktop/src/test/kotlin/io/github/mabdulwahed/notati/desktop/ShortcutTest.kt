package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.input.key.Key
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException

class ShortcutTest : WindowTest() {
    private val at = "2026-12-26T08:00:00Z"
    private fun note(id: String, title: String) = Note(id = id, title = title, body = "<p>نص الملاحظة</p>", text = "نص الملاحظة", createdAt = at, updatedAt = at)

    @Test fun `no two shortcuts are the same`() = assertEquals(Act.entries.size, Act.entries.map { it.keys }.toSet().size)

    @Test fun `the text is formed with the keys`() {
        start(listOf(note("a", "أولى")))
        desk.show("a"); desk.keysTo(Zone.TEXT); settle()
        val editing = desk.open!!.editing
        key(Key.One, ctrl = true); assertEquals(1, editing.state.heading)
        key(Key.One, ctrl = true); assertEquals(0, editing.state.heading)
        key(Key.Two, ctrl = true); assertEquals(2, editing.state.heading)
        key(Key.Zero, ctrl = true); assertEquals(0, editing.state.heading)
        for ((k, kind) in listOf(Key.Seven to ListKind.NUMBERS, Key.Eight to ListKind.BULLETS, Key.Nine to ListKind.TASKS)) { key(k, ctrl = true, shift = true); assertEquals(kind, editing.state.list) }
        key(Key.Nine, ctrl = true, shift = true); assertNull(editing.state.list)
        key(Key.Q, ctrl = true, shift = true); assertTrue(editing.state.quote); key(Key.Q, ctrl = true, shift = true)
        key(Key.A, ctrl = true); key(Key.H, ctrl = true, shift = true); key(Key.X, ctrl = true, shift = true); key(Key.B, ctrl = true)
        assertEquals(setOf(Style.HIGHLIGHT, Style.STRIKE, Style.BOLD), editing.state.styles.toSet())
        key(Key.Spacebar, ctrl = true); assertTrue(editing.state.styles.isEmpty())
        assertEquals("نص الملاحظة", editing.doc.text)
        key(Key.T, ctrl = true, shift = true); assertTrue(editing.doc.lines.any { it.table != null })
    }

    @Test fun `files and pictures are asked for with the keys`() {
        start(listOf(note("a", "أولى")))
        desk.show("a"); desk.keysTo(Zone.TEXT); settle()
        val file = File(folder.root, "عقد.txt").apply { writeText("x") }
        var asked = 0
        desk.picker = Picker({ asked++; emptyList() }, { listOf(file) }, { null }, { null })
        key(Key.I, ctrl = true, shift = true); assertEquals(1, asked)
        key(Key.A, ctrl = true, shift = true); until("the file") { desk.current("a")!!.attachments.size == 1 }
        key(Key.K, ctrl = true, shift = true); assertNotNull(desk.sheet)
    }

    @Test fun `notes and the app with the keys`() {
        start(listOf(note("a", "أولى"), note("b", "ثانية")))
        desk.show("a"); desk.keysTo(Zone.TEXT); settle()
        key(Key.P, ctrl = true, shift = true); assertTrue(store.note("a")!!.pinned)
        key(Key.M, ctrl = true, shift = true); assertNotNull(desk.sheet); key(Key.Escape); assertNull(desk.sheet)
        key(Key.L, ctrl = true, shift = true); assertNotNull(desk.sheet); key(Key.Escape)
        key(Key.N, ctrl = true, shift = true); assertNotNull(desk.sheet); key(Key.Escape)
        key(Key.F6); assertEquals(Zone.LIST, desk.zone); key(Key.F6); assertEquals(Zone.TEXT, desk.zone)
        key(Key.F1); picture("60-shortcuts"); key(Key.Escape); assertNull(desk.sheet)
        key(Key.G, ctrl = true); assertTrue(desk.grid); key(Key.G, ctrl = true); assertFalse(desk.grid)
        desk.choose(setOf("a", "b")); key(Key.P, ctrl = true, shift = true); assertTrue(store.note("b")!!.pinned)
        desk.choose(emptySet()); desk.show("b"); settle()
        key(Key.O, ctrl = true, shift = true); assertEquals(1, desk.windows.size)
        key(Key.L, ctrl = true); assertEquals(Part.LOCK, desk.section) // nothing is locked yet, so it is where that is chosen
    }

    @Test fun `the lock closes with the keys`() {
        start(listOf(note("a", "أولى")), prefs = { it.lockApp = true })
        until("open") { desk.lock.appOpen }
        hello.answer = Answer.NO
        key(Key.L, ctrl = true); assertFalse(desk.lock.appOpen)
    }

    @Test fun `the bar puts things in from one menu`() {
        start(listOf(note("a", "أولى")))
        desk.show("a"); desk.keysTo(Zone.TEXT); settle()
        press("إدراج"); picture("61-insert"); press("جدول"); assertTrue(desk.open!!.editing.doc.lines.any { it.table != null })
    }

    private fun page(vararg releases: String) = releases.joinToString(",", "[", "]")
    private fun release(tag: String, file: String?, more: String = "") = """{"html_url":"https://github.com/mabdulwahed/Notati/releases/tag/$tag","draft":false,"prerelease":false$more,"assets":[${file?.let { """{"name":"$it","browser_download_url":"https://github.com/mabdulwahed/Notati/releases/download/$tag/$it"}""" }.orEmpty()}]}"""

    @Test fun `the newest version for Windows`() {
        assertNull(newestIn(page(release("v0.6.5", null), release("v0.7.0", "notati-0.7.0-v34.apk"))))
        assertEquals("0.10.0", newestIn(page(release("v9", "notati-9.apk"), release("w1", "Notati-0.9.0.exe"), release("w2", "Notati-0.10.0.exe"), release("w3", "Notati-0.11.0.exe", ""","draft":true""")))!!.version)
        assertNull(newestIn("""[{"html_url":"https://elsewhere.example/","assets":[{"name":"Notati-3.0.0.exe","browser_download_url":"https://elsewhere.example/Notati-3.0.0.exe"}]}]"""))
        assertTrue(isNewer("0.5.1", "0.5")); assertFalse(isNewer("0.5.0", "0.5")); assertFalse(isNewer("0.4.9", "0.5.0"))
    }

    @Test fun `a new version is told of until it is put off`() {
        var answer: () -> String = { page(release("windows-0.6.0", "Notati-0.6.0.exe")) }
        start(listOf(note("a", "أولى")), updates = { Updates(it, Dispatchers.Unconfined, "0.5.0") { _, _ -> Loaded(answer().toByteArray(), null, "") } })
        assertNull(desk.updates.told)
        runBlocking { desk.updates.look() }; settle(); picture("62-update")
        press("الإصدار 0.6.0 متاح"); picture("63-update-sheet"); press("ليس الآن")
        assertNull(desk.updates.told); assertEquals("0.6.0", desk.updates.newer!!.version)
        desk.section = Part.ABOUT; settle(); picture("64-about")
        answer = { page(release("windows-0.7.0", "Notati-0.7.0.exe")) }
        runBlocking { desk.updates.look() }; assertEquals("0.7.0", desk.updates.told!!.version)
        desk.prefs.tellVersions = false; assertNull(desk.updates.told)
        answer = { throw IOException("no net") }; runBlocking { desk.updates.look() }; assertEquals(Updates.State.FAILED, desk.updates.state)
        answer = { "<html>" }; runBlocking { desk.updates.look() }; assertEquals(Updates.State.FAILED, desk.updates.state)
        answer = { page(release("windows-0.5.0", "Notati-0.5.0.exe")) }; runBlocking { desk.updates.look() }; assertNull(desk.updates.newer); settle(); picture("65-about-newest")
    }
}
