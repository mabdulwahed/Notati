package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.input.key.Key
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import org.junit.Assert.*
import org.junit.Test

class LockTest : WindowTest() {
    private fun note(id: String, title: String, folderId: String? = null, body: String = "<p dir=\"auto\">نص $title</p>") = parseHtml(body).write().let { Note(id, title = title, body = it.html, text = it.text, folderId = folderId, deviceId = "t", createdAt = "2026-12-20T08:00:00.000Z", updatedAt = "2026-12-20T08:00:00.000Z") }
    private val notes = listOf(note("a", "مفتوحة", null, "<p dir=\"auto\"><a href=\"notati://note/s\">سر</a></p>"), note("s", "سر البيت", "home"), note("t", "سر أعمق", "deep"))
    private val folders = listOf(Folder(id = "home", name = "عقود المنزل"), Folder(id = "deep", name = "داخلي", parentId = "home"), Folder(id = "work", name = "العمل"))
    private fun answered(n: Int) = until("the question") { hello.asked.size >= n }

    @Test fun `a locked folder keeps its notes out of sight`() {
        hello.answer = Answer.NO
        start(notes, folders, prefs = { it.lockedFolders = listOf("home") })
        assertEquals(listOf("a"), desk.notes.map { it.id }); assertEquals("ملاحظة مقفلة", desk.open!!.editing.doc.text.trim()); picture("80-locked-link")
        desk.startSearch(); desk.search = Search("سر"); settle(); assertTrue(desk.found.isEmpty()); desk.endSearch()
        desk.go(Place.InFolder("home")); settle(); answered(1); assertNull(desk.open); picture("81-locked-folder"); assertEquals(1, hello.asked.size)
        desk.go(Place.InFolder("deep")); settle(); answered(2); assertNull(desk.shown)
        desk.show("s"); settle(); answered(3); assertNull(desk.shown); assertTrue(desk.hidden.isNotEmpty())
        hello.answer = Answer.YES; press("فتح القفل"); until("it") { desk.hidden.isEmpty() }; assertEquals("t", desk.shown); picture("82-open-folder")
        // In its own window it goes with the others
        desk.pop("t"); settle(); assertEquals(1, desk.windows.size); type("س"); hello.answer = Answer.NO
        desk.lock.use(false); minutes += 6; desk.lock.use(true); settle(); assertEquals(Triple(setOf("home", "deep"), 0, null), Triple(desk.hidden, desk.windows.size, desk.shown))
        // A short while away is no reason
        hello.answer = Answer.YES; press("فتح القفل"); until("it") { desk.hidden.isEmpty() }; desk.lock.use(false); minutes += 4; desk.lock.use(true); settle(); assertTrue(desk.hidden.isEmpty())
    }

    @Test fun `a folder is locked from its menu`() {
        start(notes, folders); hello.setUp = false
        fun lock() { desk.menu = null; desk.lockChoice(store.folders.first { it.id == "home" })!!.run(); settle() }
        lock(); until("the words") { desk.said != null }; assertTrue(desk.hidden.isEmpty()); assertTrue("Windows Hello" in desk.said!!.text)
        hello.setUp = true; desk.show("s"); settle(); lock(); until("it") { desk.hidden == setOf("home", "deep") }; settle(); assertNotEquals("s", desk.shown); assertNull(desk.lockChoice(store.folders.first { it.id == "deep" }))
        desk.section = Part.LOCK; settle(); picture("83-lock-settings"); press("المجلدات المقفلة"); until("the folders") { desk.sheet != null }; picture("84-locked-folders"); desk.closeSheet()
        desk.section = null; desk.newNote(); settle(); assertNotNull(desk.open)
    }

    @Test fun `locks of before they went along are given to the folders, and one that comes closes`() {
        start(notes, folders, prefs = { it.lockedFolders = listOf("home", "elsewhere") }); hello.answer = Answer.NO
        until("the folder") { desk.prefs.lockedFolders == listOf("elsewhere") }; assertTrue(store.folders.single { it.id == "home" }.isLocked); assertEquals(setOf("home", "deep"), desk.hidden)
        desk.show("a"); settle(); store.save(store.note("a")!!.copy(folderId = "work")); settle(); assertEquals("a", desk.shown)
        store.lock("work", true); settle(); assertTrue("work" in desk.hidden); assertNull(desk.shown) // as when it comes from the phone
        saved(); close(); start(); assertEquals(setOf("home", "deep", "work"), desk.hidden)
    }

    @Test fun `the whole app is locked`() {
        hello.answer = Answer.NO
        start(notes, folders, prefs = { it.lockApp = true })
        answered(1); picture("85-locked-app"); assertTrue(runCatching { named("مفتوحة") }.isFailure)
        key(Key.N, ctrl = true); assertNull(store.notes.find { it.title.isEmpty() }); type("س"); hello.answer = Answer.NO
        hello.answer = Answer.YES; key(Key.Enter); until("it") { desk.lock.appOpen }; named("مفتوحة"); desk.keysTo(Zone.TEXT); settle(); type("قبل القفل "); desk.askNote("a") {}; settle() ; hello.answer = Answer.NO
        desk.lock.use(false); minutes += 5; desk.lock.use(true); settle(); assertEquals(false to null, desk.lock.appOpen to desk.sheet); assertTrue(store.note("a")!!.text, "قبل القفل" in store.note("a")!!.text)
    }

    @Test fun `at once is not while Windows itself asks`() {
        start(notes, folders, prefs = { it.lockApp = true; it.lockAfter = 0 })
        until("it") { desk.lock.appOpen }
        desk.lock.during { desk.lock.use(false) }; assertTrue(desk.lock.appOpen); desk.lock.use(true); assertTrue(desk.lock.appOpen)
        desk.lock.use(false); assertFalse(desk.lock.appOpen)
    }
}
