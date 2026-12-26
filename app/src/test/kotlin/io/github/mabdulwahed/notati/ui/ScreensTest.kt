package io.github.mabdulwahed.notati.ui

import androidx.activity.ComponentActivity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.Color as Ink
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.core.graphics.withTranslation
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.mabdulwahed.notati.*
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.draw.DrawView
import io.github.mabdulwahed.notati.draw.readDrawing
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.enter
import io.github.mabdulwahed.notati.text.insertNoteLink
import io.github.mabdulwahed.notati.text.noteHref
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.sameHtml
import io.github.mabdulwahed.notati.text.setSectionOpen
import io.github.mabdulwahed.notati.text.write
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** Goes through the screens, and leaves pictures of them in build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ar-w400dp-h840dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<App>()
    private lateinit var activity: ComponentActivity
    private fun activity(to: ComponentActivity) { activity = to }

    private val pages = HashMap<String, Loaded>()

    @Before fun load() {
        // It keeps the folders of the first test that shares a file, and each test has folders of its own.
        androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.let { (it.get(null) as MutableMap<*, *>).clear() }
        app.loadPage = { url, _ -> pages[url] ?: throw IOException("offline") }
        val until = System.currentTimeMillis() + 10_000
        while (!app.store.loaded && System.currentTimeMillis() < until) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        val store = app.store
        store.saveFolders(listOf(Folder("work", "العمل", icon = "briefcase"), Folder("proj", "مشاريع 2026", "work", icon = "rocket"), Folder("meet", "اجتماعات", "work", icon = "users"), Folder("me", "شخصي", icon = "user"), Folder("trips", "رحلات", "me", icon = "plane")))
        store.save(Label("design", "تصميم", "blue")); store.save(Label("follow", "متابعة", "orange")); store.save(Label("travel", "سفر", "green"))
        val day = { n: Long -> Instant.now().minus(Duration.ofDays(n)).toString() }
        val tasks = listOf("تجربة المزامنة" to false, "مراجعة نصوص الواجهة" to false, "كتابة الخطة" to true)
        store.save(listOf(
            Note("tasks", "مهام قبل الإطلاق", """<ul data-type="taskList">""" + tasks.joinToString("") { (t, d) -> """<li data-type="taskItem" data-checked="$d"><div><p>$t</p></div></li>""" } + "</ul>", tasks.joinToString("\n") { it.first }, "meet", createdAt = day(0)),
            Note("ask", "أسئلة لاجتماع الأحد", "<p>متى نبدأ التجربة؟ ومن يراجع النتائج؟</p>", "متى نبدأ التجربة؟ ومن يراجع النتائج؟", "meet", "green", createdAt = day(1)),
            Note("en", "Design review notes", "<p>Spacing, icons and dark mode</p>", "Spacing, icons and dark mode", "meet", labels = listOf("design", "travel"), createdAt = day(3)),
            Note("show", "أفكار العرض الربعي", "<p>ثلاث شرائح تكفي: الهدف ثم النتائج</p>", "ثلاث شرائح تكفي: الهدف ثم النتائج", "meet", "blue", createdAt = day(12)),
            Note("gone", "محذوفة", "<p>نص</p>", "نص", trashed = true, trashedAt = now(), createdAt = day(5)),
        ), touch = false)
    }

    private fun button(name: String) = rule.onNodeWithContentDescription(name)
    /** One of the tools of a note, which are away until they are asked for. */
    private fun tool(name: String): SemanticsNodeInteraction {
        if (rule.onAllNodesWithContentDescription("إظهار شريط الأدوات").fetchSemanticsNodes().isNotEmpty()) { button("إظهار شريط الأدوات").performClick(); rule.waitForIdle() }
        return button(name)
    }
    private fun row(name: String) = rule.onAllNodes(hasText(name) and hasClickAction()).onFirst()
    private fun openMeetings() { row("اجتماعات").performClick(); rule.waitForIdle() }

    private fun start() { ActivityScenario.launch(NotatiActivity::class.java).onActivity { activity = it }; rule.waitForIdle() }

    private fun shot(name: String) { rule.waitForIdle(); picture(name) }
    /** Without waiting for a page that never rests. */
    private fun picture(name: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread {
            val canvas = Canvas(bitmap)
            root.draw(canvas)
            // Sheets, menus and dialogs are windows of their own.
            val windows = Class.forName("android.view.WindowManagerGlobal").run { getDeclaredField("mViews").apply { isAccessible = true }.get(getMethod("getInstance").invoke(null)) as List<*> }
            for (view in windows) if (view !== root) (view as View).let { v ->
                val at = v.layoutParams as android.view.WindowManager.LayoutParams
                val place = android.graphics.Rect()
                android.view.Gravity.apply(at.gravity, v.width, v.height, android.graphics.Rect(0, 0, root.width, root.height), at.x, at.y, place)
                if (at.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) canvas.drawColor(0x66000000)
                canvas.withTranslation(place.left.toFloat(), place.top.toFloat()) { v.draw(this) }
            }
        }
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun editor(v: View = activity.window.decorView): NoteEditText? = v as? NoteEditText ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { editor(g.getChildAt(it)) } }

    private fun pictured(): Note {
        fun att(id: String, name: String, type: String, mime: String, size: Int) = buildJsonObject { put("id", id); put("name", name); put("type", type); put("mime", mime); put("size", size) }
        val note = Note("pictured", "ملخص اجتماع تطوير التطبيق", """<p>اتفقنا على <strong>اعتماد التصميم الجديد</strong> والبدء بالمحرر لأنه أصعب جزء.</p><h2>الخطوات التالية</h2><ul data-type="taskList"><li data-type="taskItem" data-checked="false"><label><input type="checkbox"><span></span></label><div><p>إرسال صور الشاشات</p></div></li></ul><div data-attachment="p"></div><p>Next review on Sunday.</p>""",
            "اتفقنا على اعتماد التصميم الجديد والبدء بالمحرر لأنه أصعب جزء.\nالخطوات التالية\nإرسال صور الشاشات\nNext review on Sunday.", "meet", pinned = true, labels = listOf("design"),
            attachments = listOf(att("p", "p.png", "image", "image/png", 9), att("p2", "p.png", "image", "image/png", 9), att("f", "محضر الاجتماع.pdf", "file", "application/pdf", 245760)).map(::Attachment))
        val picture = Bitmap.createBitmap(1200, 500, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply { drawColor(Color.rgb(205, 225, 230)); drawCircle(900f, 140f, 60f, Paint().apply { color = Color.WHITE }) }
        app.store.fileOf(note.attachments[0]).apply { parentFile!!.mkdirs(); outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        app.store.save(note)
        return note
    }

    @Test fun `an answer that is no JSON closes nothing, and the title is found later`() {
        val link = "https://x.com/a/status/20"; val asked = "https://publish.x.com/oembed?omit_script=1&dnt=true&url=$link"
        pages[asked] = Loaded("<html>busy</html>".toByteArray(), "text/html", asked)
        app.store.save(Note("post", "", "<p>$link</p>", link))
        ActivityScenario.launch(NotatiActivity::class.java).onActivity(::activity); rule.waitForIdle()
        fun wait(done: () -> Boolean) { val until = System.currentTimeMillis() + 3000; while (!done() && System.currentTimeMillis() < until) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() } }
        rule.runOnUiThread { app.titles.want("post") }
        wait { false }
        assertEquals("", app.store.note("post")!!.title)
        pages[asked] = Loaded("""{"author_name":"A","html":"<p>كلام المنشور</p>"}""".toByteArray(), "application/json", asked)
        rule.runOnUiThread { app.titles.want("post") }
        wait { app.store.note("post")!!.title.isNotEmpty() }
        assertTrue("كلام المنشور" in app.store.note("post")!!.title)
    }

    @Test fun `a drawing that can't be stored stays on its page`() {
        ActivityScenario.launch(NotatiActivity::class.java).onActivity(::activity); rule.waitForIdle()
        rule.onAllNodes(hasText("كل الملاحظات") and hasClickAction()).onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Design review notes").performClick(); rule.waitForIdle()
        button("إرفاق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("رسم").performClick(); rule.waitForIdle()
        fun view(v: View): DrawView? = v as? DrawView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { view(g.getChildAt(it)) } }
        val page = view(activity.window.decorView)!!
        rule.runOnUiThread {
            val at = android.os.SystemClock.uptimeMillis()
            for ((i, action) in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP).withIndex()) page.dispatchTouchEvent(android.view.MotionEvent.obtain(at, at + i * 20, action, 100f + i * 60, 200f + i * 40, 0))
        }
        rule.waitForIdle()
        val inTheWay = File(app.cacheDir, "drawing.png").apply { mkdirs() }
        fun done(until: () -> Boolean) { rule.onNodeWithText("تم").performClick(); val end = System.currentTimeMillis() + 5000; while (!until() && System.currentTimeMillis() < end) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle() } }
        fun told() = rule.onAllNodesWithText("لم يُحفظ الرسم").fetchSemanticsNodes().isNotEmpty()
        done(::told); assertTrue(told())
        rule.onNodeWithText("إلغاء").performClick(); rule.waitForIdle()
        inTheWay.delete()
        done { view(activity.window.decorView) == null }
        assertNull(view(activity.window.decorView))
        assertTrue(app.store.note("en")!!.attachments.single().isDrawing)
    }

    /** Picks a file that takes two seconds to copy, for the open note. */
    private fun pickSlowly(name: String, type: String = "video/mp4") {
        button("إرفاق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("ملف").performClick(); rule.waitForIdle()
        val asked = shadowOf(activity).nextStartedActivityForResult.intent
        val uri = Uri.parse("content://slow/$name")
        var left = 20
        shadowOf(app.contentResolver).registerInputStream(uri, object : java.io.InputStream() {
            override fun read() = -1
            override fun read(b: ByteArray, o: Int, n: Int): Int { if (left-- <= 0) return -1; Thread.sleep(100); return minOf(n, 1000) }
        })
        rule.runOnUiThread { shadowOf(activity).receiveResult(asked, android.app.Activity.RESULT_OK, Intent().setData(uri)) }
        rule.waitForIdle()
    }
    private fun untilHere(id: () -> String) {
        val until = System.currentTimeMillis() + 8000
        while (app.incoming.isFor(id()) && System.currentTimeMillis() < until) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        rule.waitForIdle()
    }

    @Test fun `a file goes on into its note when the note is closed or its page made anew`() {
        ActivityScenario.launch(NotatiActivity::class.java).onActivity(::activity); rule.waitForIdle()
        rule.onAllNodes(hasText("كل الملاحظات") and hasClickAction()).onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Design review notes").performClick(); rule.waitForIdle()
        fun files() = app.store.note("en")!!.attachments.size
        pickSlowly("one.mp4")
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        assertEquals(0, files()); untilHere { "en" }
        assertEquals(1, files())
        assertTrue(app.store.fileOf(app.store.note("en")!!.attachments.single()).length() == 20_000L)

        rule.onNodeWithText("Design review notes").performClick(); rule.waitForIdle()
        pickSlowly("two.mp4")
        rule.onNodeWithText("يُضاف الملف إلى الملاحظة…").assertExists()
        rule.runOnUiThread { app.store.rewrite(app.store.note("en")!!.copy(title = "changed there")) }; rule.waitForIdle()
        untilHere { "en" }
        rule.onNodeWithText("يُضاف الملف إلى الملاحظة…").assertDoesNotExist()
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        assertEquals(2, files()); assertEquals("changed there", app.store.note("en")!!.title)
        assertEquals("Spacing, icons and dark mode", app.store.note("en")!!.text)
    }

    @Test fun `a new note is kept for the file that is on its way to it`() {
        ActivityScenario.launch(NotatiActivity::class.java).onActivity(::activity); rule.waitForIdle()
        val before = app.store.notes.map { it.id }.toSet()
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        pickSlowly("new.mp4")
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        val new = app.store.notes.single { it.id !in before }.id
        untilHere { new }
        assertEquals(1, app.store.note(new)!!.attachments.size)
    }

    private fun holdPicture(id: String) {
        val body = editor()!!
        rule.runOnUiThread {
            val line = body.layout.getLineForOffset(body.doc.startOf(body.doc.lines.indexOfFirst { it.attachment == id }))
            val y = (body.layout.getLineTop(line) + body.layout.getLineBottom(line)) / 2f
            val now = android.os.SystemClock.uptimeMillis()
            fun send(action: Int, at: Long) = body.dispatchTouchEvent(android.view.MotionEvent.obtain(now, at, action, body.width / 2f, y, 0))
            send(android.view.MotionEvent.ACTION_DOWN, now)
            body.performLongClick()
            send(android.view.MotionEvent.ACTION_UP, now + 900)
        }
        rule.waitForIdle()
        assertEquals("nothing is selected", body.selectionStart, body.selectionEnd)
    }

    @Test fun `a picture held down has a menu, and can be taken out and brought back`() {
        val note = pictured()
        val file = app.store.fileOf(note.attachments[0])
        start(); openMeetings()
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500)
        fun hold() = holdPicture("p")
        hold(); shot("picture-menu")
        rule.onNodeWithText("حذف من الملاحظة").performClick(); rule.waitForIdle()
        rule.onNodeWithText("حذف").performClick(); rule.waitForIdle()
        assertTrue(editor()!!.doc.lines.none { it.attachment == "p" })
        rule.runOnUiThread { editor()!!.undo() }
        rule.waitForIdle()
        assertTrue(editor()!!.doc.lines.any { it.attachment == "p" })
        hold()
        rule.onNodeWithText("حذف من الملاحظة").performClick(); rule.waitForIdle()
        rule.onNodeWithText("حذف").performClick(); rule.waitForIdle()
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
        assertEquals(listOf("p2", "f"), app.store.note(note.id)!!.attachments.map { it.id })
        kotlinx.coroutines.runBlocking { app.store.written() }
        assertTrue("it stays for the earlier version", file.exists())
    }

    @Test fun `the tools of a note are away each time it is opened`() {
        val note = pictured(); start(); openMeetings(); rule.onNodeWithText(note.title).performClick(); rule.waitForIdle()
        shot("tools-away")
        rule.onAllNodesWithContentDescription("عريض").assertCountEquals(0)
        button("إرفاق").assertHeightIsAtLeast(48.dp).performClick(); rule.waitForIdle(); shot("attach-floating")
        rule.onNodeWithText("تسجيل").assertExists()
        rule.onAllNodesWithContentDescription("عريض").assertCountEquals(0)
        button("إرفاق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("تسجيل").assertDoesNotExist()
        val place = button("إرفاق").getUnclippedBoundsInRoot()
        button("إظهار شريط الأدوات").assertHeightIsAtLeast(48.dp).performClick(); rule.waitForIdle(); shot("tools")
        val inBar = button("إرفاق").assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        assertTrue("the paperclip stays in its corner: $place, $inBar", kotlin.math.abs((place.left - inBar.left).value) <= 8 && kotlin.math.abs((place.top - inBar.top).value) <= 8)
        button("إرفاق").performClick(); rule.waitForIdle(); shot("attach-bar")
        button("التنسيق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("تسجيل").assertDoesNotExist()
        button("التنسيق").performClick(); rule.waitForIdle()
        button("إخفاء شريط الأدوات").performClick(); rule.waitForIdle()
        button("إظهار شريط الأدوات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
        rule.onNodeWithText(note.title).performClick(); rule.waitForIdle()
        rule.onAllNodesWithContentDescription("عريض").assertCountEquals(0)
    }

    @Test fun `a link shows the picture, title and site of its page`() {
        val url = "https://www.example.com/long-address-of-an-article/?taid=6b2bf015ee45b30001cc564e&utm_campaign=trueanthem"
        pages[url] = Loaded("""<html><head><title>x</title><meta property="og:title" content="I replaced one app &amp; never looked back"><meta property="og:image" content="/a.png"></head>""".toByteArray(), "text/html; charset=utf-8", url)
        val picture = Bitmap.createBitmap(1200, 630, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(60, 110, 160)) }
        pages["https://www.example.com/a.png"] = Loaded(ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), "image/png", url)
        val html = url.replace("&", "&amp;")
        app.store.save(listOf(
            Note("link", "مقال للقراءة", "<p>أول سطر</p><p>$html</p><p>https://other.example.org/page</p>", "أول سطر\n$url\nhttps://other.example.org/page", "meet", createdAt = now(), updatedAt = now()),
            Note("bare", "", "<p>$html</p>", url, "meet", createdAt = now(), updatedAt = now()),
        ), touch = false)
        start(); openMeetings()
        rule.waitUntil(5000) { rule.onAllNodesWithText("I replaced one app & never looked back").fetchSemanticsNodes().size == 2 }
        Thread.sleep(300); shot("links")
        rule.onAllNodesWithText("example.com").assertCountEquals(2)
        rule.onAllNodesWithText("taid", substring = true).assertCountEquals(0)
        button("عرض شبكي").performClick(); rule.waitForIdle(); Thread.sleep(500); shot("links-grid")
        rule.onNodeWithText("مقال للقراءة").performClick(); rule.waitForIdle(); Thread.sleep(300)
        val body = editor()!!
        rule.waitUntil(5000) { body.previewOf(url)?.picture != null }
        rule.waitForIdle(); shot("link-note")
        fun hold(line: Int) { body.onHoldLink(body.doc.cardOf(line) ?: body.doc.loneLink(line)!!); rule.waitForIdle() }
        hold(1); shot("link-menu")
        rule.onNodeWithText("نسخ الرابط").performClick(); rule.waitForIdle()
        assertEquals(url, app.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text)
        hold(1)
        rule.onNodeWithText("عرض كنص بدل البطاقة").performClick(); rule.waitForIdle(); Thread.sleep(300); shot("link-text")
        assertNull(body.doc.cardOf(1))
        hold(1)
        rule.onNodeWithText("عرض كبطاقة").performClick(); rule.waitForIdle()
        assertEquals(url, body.doc.cardOf(1)?.href)
        hold(2)
        rule.onNodeWithText("حذف الرابط").performClick(); rule.waitForIdle()
        assertEquals("أول سطر\n$url", body.doc.text)
    }

    private fun share(intent: Intent) { ActivityScenario.launch<ShareActivity>(intent.setClass(app, ShareActivity::class.java)).onActivity { shared = it }; rule.waitForIdle() }
    private lateinit var shared: ShareActivity

    private fun saveShare(): Note {
        val before = app.store.notes.map { it.id }.toSet()
        rule.onNodeWithText("حفظ").performClick()
        val until = System.currentTimeMillis() + 10_000
        while (!shared.isFinishing && System.currentTimeMillis() < until) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("the window closes", shared.isFinishing)
        return app.store.notes.single { it.id !in before }
    }

    @Test fun `a page shared from another app is saved in the chosen folder`() {
        share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Example page").putExtra(Intent.EXTRA_TEXT, "سطر أول\nhttps://example.com/a?b=1&c=2"))
        activity(shared); shot("share")
        row("اجتماعات").performClick()
        shot("share-folder")
        val note = saveShare()
        assertEquals("Example page" to "meet", note.title to note.folderId)
        assertTrue(note.body, sameHtml("""<p>سطر أول</p><p><a target="_blank" rel="noopener noreferrer nofollow" href="https://example.com/a?b=1&amp;c=2">https://example.com/a?b=1&amp;c=2</a></p>""", note.body))
        assertEquals("حُفظت في «اجتماعات»", ShadowToast.getTextOfLatestToast())
    }

    private val post = "https://x.com/some_one/status/20"
    private val postSaid = "https://publish.x.com/oembed?omit_script=1&dnt=true&url=$post"
    private fun soon(what: () -> Boolean) = rule.waitUntil(8000) { shadowOf(Looper.getMainLooper()).idle(); what() }

    @Test fun `a shared post gives its words to the title and the card`() {
        pages[postSaid] = Loaded("""{"author_name":"اسم الحساب","html":"<p>خمس طرق لترتيب ملاحظات العمل اليومية</p>"}""".toByteArray(), "application/json", postSaid)
        share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$post?s=46"))
        soon { rule.onAllNodesWithText("خمس طرق لترتيب ملاحظات العمل اليومية").fetchSemanticsNodes().isNotEmpty() }
        activity(shared); shot("share-post")
        row("اجتماعات").performClick()
        val note = saveShare()
        assertEquals("خمس طرق لترتيب ملاحظات العمل اليومية", note.title)
    }

    @Test fun `a post is shown with who wrote it`() {
        pages[postSaid] = Loaded("""{"author_name":"اسم الحساب","html":"<p>خمس طرق لترتيب ملاحظات العمل اليومية، جربت الثالثة وكانت الأنفع</p>"}""".toByteArray(), "application/json", postSaid)
        val note = Note("post", "خمس طرق لترتيب ملاحظات العمل", "<p>$post</p>", post, "meet")
        app.store.save(note)
        start(); openMeetings(); soon { rule.onAllNodesWithText("اسم الحساب · X").fetchSemanticsNodes().isNotEmpty() }; shot("post-list"); rule.onNodeWithText("اسم الحساب · X").assertExists()
        row(note.title).performClick(); rule.waitForIdle(); Thread.sleep(500); shot("post-note")
    }

    @Test fun `a note of a link is titled later when there was no internet, and only once`() {
        val url = "https://example.com/a"
        app.store.save(Note("old", "", "<p>$url</p>", url, "meet"))
        app.store.save(Note("words", "", "<p>نص $url</p>", "نص $url", "meet"))
        share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, post))
        val note = saveShare()
        assertEquals("", note.title)
        app.loadPage = { at, _ -> if (at == url) Loaded("<title>عنوان الصفحة</title>".toByteArray(), "text/html; charset=utf-8", url) else throw io.github.mabdulwahed.notati.data.Refused("404") }
        soon { app.titles.look(); app.store.note(note.id)!!.title.isNotEmpty() && app.store.note("old")!!.title.isNotEmpty() }
        assertEquals("منشور من \u200e@some_one\u200e على X", app.store.note(note.id)!!.title)
        assertEquals("عنوان الصفحة", app.store.note("old")!!.title)
        assertEquals("", app.store.note("words")!!.title)
        app.store.save(app.store.note("old")!!.copy(title = ""))
        app.titles.look(); Thread.sleep(300); rule.waitForIdle()
        assertEquals("", app.store.note("old")!!.title)
    }

    @Test fun `what a chat app calls a photo is said in Arabic`() {
        assertEquals("صورة من Sara · 25 ديسمبر", app.inAppLanguage(false).titleFrom("Photo from Sara", "25 ديسمبر"))
        assertEquals("صورة من Sara · 25 ديسمبر", app.inAppLanguage(false).titleFrom("2 Photos from Sara".drop(2), "25 ديسمبر"))
        assertEquals("Letters from home", app.inAppLanguage(false).titleFrom("Letters from home", "25 ديسمبر"))
    }

    @Test fun `the app starts where it is told to, and new notes go to their folder`() {
        start()
        button("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("يبدأ التطبيق بـ").performScrollTo(); shot("settings-start")
        rule.onNodeWithText("يبدأ التطبيق بـ").performClick(); rule.waitForIdle(); shot("start-with")
        rule.onAllNodesWithText("كل الملاحظات").onLast().performClick(); rule.waitForIdle()
        assertEquals(listOf(Screen.Home, Screen.Notes(Place.All)), app.prefs.firstPages())
        rule.onNodeWithText("الملاحظات الجديدة في").performScrollTo().performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("رحلات").onLast().performClick(); rule.waitForIdle()
        rule.onNodeWithText("ما تشاركه من التطبيقات في").performScrollTo().performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("شخصي").onLast().performClick(); rule.waitForIdle(); shot("settings-start-chosen")
        assertEquals("trips" to "me", app.prefs.newFolder to app.prefs.shareFolder)

        rule.onNodeWithText("نوتاتي").performClick(); rule.waitForIdle()
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        rule.onNodeWithText("نوتاتي").assertExists()
        rule.runOnUiThread { editor()!!.setText("نص جديد") }
        rule.onNodeWithText("نوتاتي").performClick(); rule.waitForIdle()
        assertEquals("trips", app.store.notes.single { it.text == "نص جديد" }.folderId)

        share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "س").putExtra(Intent.EXTRA_TEXT, "نص"))
        assertEquals("me", saveShare().folderId)
        app.store.delete(app.store.folders.single { it.id == "me" })
        share(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "س").putExtra(Intent.EXTRA_TEXT, "نص"))
        assertNull(saveShare().folderId)
    }

    @Test fun `the app starts with all notes`() {
        app.prefs.chooseStart(Start.ALL); start()
        button("عرض شبكي").assertExists(); shot("starts-with-all")
        activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.onNodeWithText("مجلداتي").assertExists()
    }

    @Test fun `the app starts with the last note`() {
        app.prefs.chooseStart(Start.LAST); app.prefs.openedNote("ask"); start()
        assertTrue(editor()!!.text.toString().startsWith("متى"))
    }

    @Test fun `the app starts with the folders when the last note is gone`() {
        app.prefs.chooseStart(Start.LAST); app.prefs.openedNote("nothing"); start()
        rule.onNodeWithText("مجلداتي").assertExists()
    }

    @Test fun `a shared file gives its name and app to the note`() {
        val uri = Uri.parse("content://com.whatsapp.provider.media/item/1")
        class Media : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun query(uri: Uri, columns: Array<String>?, where: String?, values: Array<String>?, order: String?) =
                android.database.MatrixCursor(arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("عقد الإيجار.pdf")) }
            override fun getType(uri: Uri) = "application/pdf"
            override fun insert(uri: Uri, values: android.content.ContentValues?) = null
            override fun delete(uri: Uri, where: String?, values: Array<String>?) = 0
            override fun update(uri: Uri, values: android.content.ContentValues?, where: String?, args: Array<String>?) = 0
        }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("com.whatsapp.provider.media", Media().also { it.onCreate() })
        shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(ByteArray(2000)))
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = "com.whatsapp"
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.whatsapp"; nonLocalizedLabel = "WhatsApp" }
            providers = arrayOf(android.content.pm.ProviderInfo().apply { packageName = "com.whatsapp"; name = "Media"; authority = "com.whatsapp.provider.media" })
        })
        share(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri))
        rule.waitUntil(5000) { rule.onAllNodesWithText("عقد الإيجار · WhatsApp").fetchSemanticsNodes().isNotEmpty() }
        activity(shared); shot("share-named")
        assertEquals("عقد الإيجار · WhatsApp", saveShare().title)
    }

    @Test fun `shared files go to the inbox when no folder is chosen`() {
        val uri = Uri.parse("content://other.app/1")
        shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(ByteArray(2000)))
        shadowOf(app.contentResolver).registerInputStream(Uri.parse("content://other.app/2"), ByteArrayInputStream(ByteArray(10)))
        share(Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri, Uri.parse("content://other.app/2"), Uri.parse("file:///data/data/x/notati.db"))))
        activity(shared); shot("share-files")
        val note = saveShare()
        assertEquals(listOf(2000L, 10L), note.attachments.map { app.store.fileOf(it).length() })
        assertNull(note.folderId)
    }

    @Test fun `the icon on the home screen is chosen in the settings`() {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        fun shown() = app.packageManager.queryIntentActivities(main, 0).map { it.activityInfo.name.substringAfterLast('.') to it.activityInfo.targetActivity?.substringAfterLast('.') }
        assertEquals("the icon that is on the home screen since before the choice", listOf("MainActivity" to "NotatiActivity"), shown())
        start(); button("الإعدادات").performClick()
        for ((number, name) in listOf(13 to "Icon13", 20 to "Icon20", 8 to "MainActivity")) {
            rule.onNodeWithText("أيقونة التطبيق").performScrollTo().performClick(); rule.waitForIdle()
            if (number == 13) shot("settings-icons")
            button("أيقونة $number").performScrollTo().performClick(); rule.waitForIdle()
            assertEquals(listOf(name to "NotatiActivity"), shown()); assertEquals(number, AppIcon.chosen(app).number)
        }
        shot("settings-icon")
    }

    /** Every icon as a launcher would show it, and in one colour */
    @Test fun `every icon can be drawn`() {
        val icons = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS).activities!!.filter { it.targetActivity != null }
        assertEquals(APP_ICONS.size, icons.size)
        val sheet = Bitmap.createBitmap(10 * 160, 4 * 160, Bitmap.Config.ARGB_8888); val canvas = Canvas(sheet); canvas.drawColor(0xff7090a0.toInt())
        for ((i, icon) in APP_ICONS.withIndex()) {
            val own = icons.single { it.name.endsWith(if (icon == AppIcon.OWN) ".MainActivity" else ".Icon${icon.number}") }
            val whole = app.getDrawable(own.iconResource) as android.graphics.drawable.AdaptiveIconDrawable
            for ((k, layers) in listOf(listOf(whole.background, whole.foreground), listOf(whole.monochrome!!)).withIndex()) {
                canvas.save(); canvas.translate(i % 10 * 160f + 10, (i / 10 * 2 + k) * 160f + 10); canvas.clipRect(0, 0, 140, 140)
                for (layer in layers) { layer.setBounds(-35, -35, 175, 175); layer.draw(canvas) }
                canvas.restore()
            }
        }
        File("build/screens").mkdirs(); File("build/screens/icons.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `text follows the settings`() {
        val note = pictured()
        start()
        button("الإعدادات").performClick()
        shot("settings")
        rule.onNodeWithText("الخط").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Inter + IBM Plex Sans Arabic").performClick(); rule.waitForIdle()
        shot("settings-font")
        rule.onNodeWithContentDescription("النص العربي").performSemanticsAction(SemanticsActions.SetProgress) { it(125f) }
        rule.onNodeWithContentDescription("النص الإنجليزي").performSemanticsAction(SemanticsActions.SetProgress) { it(90f) }
        assertEquals(TextLook(true, 125, 90), app.prefs.text)
        assertEquals("kept for the next time", TextLook(true, 125, 90), Prefs(app.getSharedPreferences("app", 0)).text)
        shot("settings-sizes")
        rule.onNodeWithText("رخص الخطوط").performScrollTo()
        shot("settings-end")
        rule.onNodeWithText("رخص الخطوط").performClick()
        shot("licences")
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).onFirst().performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitForIdle()
        rule.onNodeWithText("فاتح أو داكن").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("داكن").performClick(); rule.waitForIdle()
        assertEquals(true, app.prefs.dark)
        shot("settings-dark")
        rule.onNodeWithText("فاتح أو داكن").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("حسب الجهاز").performClick(); rule.waitForIdle()
        assertEquals(null, app.prefs.dark)
        rule.onNodeWithText("نوتاتي").performClick()
        shot("home-font"); openMeetings(); shot("notes-font")
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500); shot("note-font")
        val sp = activity.resources.displayMetrics.scaledDensity
        assertEquals(17 * 1.25f * sp, editor()!!.textSize, .5f)
    }

    @Test fun `the first note is shown, edited and saved`() {
        val sample = app.store.notes.first { it.title == SAMPLE_TITLE }
        assertTrue(sameHtml(SAMPLE, sample.body))
        start()
        row("الوارد").performClick()
        row(sample.title).performClick()
        shot("sample")
        val body = editor()!!
        rule.runOnUiThread { body.requestFocus(); body.setSelection(3); body.text.insert(3, "XX") }
        tool("التنسيق").performClick()
        shot("format")
        button("إزالة التنسيق").assertHeightIsAtLeast(48.dp)
        rule.onAllNodesWithContentDescription("إعادة").assertCountEquals(1) // at the top only
        rule.onNodeWithText("عنوان فرعي").performClick()
        button("إغلاق").performClick()
        tool("إرفاق").performClick()
        shot("attach")
        rule.onNodeWithText("الوارد").performClick()
        val saved = app.store.note(sample.id)!!
        assertTrue(saved.body, saved.body.startsWith("<h2 dir=\"auto\">هذهXX"))
        assertTrue(saved.updatedAt > sample.updatedAt)
    }

    @Test fun `opening a note or folding a section is not an edit, and an empty new note is not kept`() {
        val note = pictured()
        val before = app.store.note(note.id)
        start(); openMeetings()
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500); shot("note")
        rule.onNodeWithText("اجتماعات").performClick()
        assertEquals(before, app.store.note(note.id))
        val count = app.store.notes.size
        button("ملاحظة جديدة").performClick()
        shot("new")
        rule.onNodeWithText("اجتماعات").performClick()
        assertEquals(count, app.store.notes.size)

        val sample = app.store.notes.first { it.title == SAMPLE_TITLE }
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        val body = editor()!!
        rule.runOnUiThread { body.text.insert(0, "نص") }
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
        val new = app.store.notes.maxBy { it.updatedAt }
        assertEquals("نص" to "meet", new.text to new.folderId)
        row("نص").performClick(); rule.waitForIdle()
        assertTrue("only a new note is opened for writing", !editor()!!.hasFocus())
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()

        rule.onNodeWithText("نوتاتي", useUnmergedTree = true).performClick()
        row("كل الملاحظات").performClick(); rule.waitForIdle()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(sample.title))
        row(sample.title).performClick(); rule.waitForIdle()
        val open = editor()!!
        rule.runOnUiThread { open.change { d, _, _ -> d.setSectionOpen(d.lines.indexOfFirst { it.kind == io.github.mabdulwahed.notati.text.Kind.SUMMARY }, false) } }
        rule.onNodeWithText("كل الملاحظات").performClick(); rule.waitForIdle()
        val folded = app.store.note(sample.id)!!
        assertTrue("open=" !in folded.body)
        assertEquals(sample.updatedAt, folded.updatedAt)
    }

    @Test fun `the interface can be in English, and stays so`() {
        val note = pictured()
        val scenario = ActivityScenario.launch(NotatiActivity::class.java).onActivity { activity = it }; rule.waitForIdle()
        button("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("اللغة").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("English").performClick(); rule.waitForIdle()
        scenario.onActivity { activity = it }; rule.waitForIdle()
        // Still on the settings page
        rule.onNodeWithText("Appearance").assertExists()
        shot("en-settings")
        assertTrue(Prefs(app.getSharedPreferences("app", 0)).english)
        fun left(name: String) = rule.onNodeWithText(name).getUnclippedBoundsInRoot().left.value
        assertTrue("the back button is on the left", left("Notati") < 60)
        rule.onNodeWithText("Notati").performClick(); rule.waitForIdle()
        shot("en-home")
        rule.onNodeWithText("My folders").assertExists()
        openMeetings(); Thread.sleep(300)
        shot("en-notes")
        rule.onNodeWithText(note.title).performClick(); rule.waitForIdle(); Thread.sleep(500)
        shot("en-note")
        rule.onNodeWithContentDescription("Edited: Today", substring = true).assertExists()
        button("Show the tools").performClick(); rule.waitForIdle()
        button("Attach").performClick(); shot("en-attach")
        activity.runOnUiThread { repeat(2) { activity.onBackPressedDispatcher.onBackPressed() } }; rule.waitForIdle()
        button("New note").performClick(); rule.waitForIdle(); shot("en-new")
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
        row("أسئلة لاجتماع الأحد").performTouchInput { longClick() }; rule.waitForIdle()
        button("Archive").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Archived").assertExists()
        shot("en-archived")
    }

    @Test @Config(qualifiers = "en-w400dp-h840dp-xhdpi")
    fun `a phone in English shows the app in Arabic until English is chosen`() {
        start()
        rule.onNodeWithText("مجلداتي").assertExists()
        rule.onNodeWithText("My folders").assertDoesNotExist()
    }

    @Test fun `all files are on one page, which leads to their notes`() {
        val note = pictured()
        app.store.save(app.store.note("en")!!.copy(trashed = true, trashedAt = now(), attachments = listOf(note.attachments[2])), touch = false)
        for (att in note.attachments.drop(1)) app.store.fileOf(att).apply { parentFile!!.mkdirs(); writeText("x") }
        val (picture, _, pdf) = note.attachments
        start(); button("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("المرفقات على الهاتف").performScrollTo().performClick(); rule.waitForIdle(); Thread.sleep(500)
        shot("files")
        rule.onAllNodesWithText(pdf.name).assertCountEquals(2)
        rule.onAllNodesWithText(pdf.name).onFirst().performClick(); rule.waitForIdle()
        assertTrue("Next review" in editor()!!.text)
        rule.onNodeWithText("المرفقات").performClick(); rule.waitForIdle()

        rule.onAllNodesWithText(pdf.name).onFirst().performTouchInput { longClick() }; rule.waitForIdle()
        shot("files-menu")
        rule.onNodeWithText("مشاركة").performClick(); rule.waitForIdle()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
        fun delete(name: String) {
            rule.onAllNodesWithText(name).onFirst().performTouchInput { longClick() }; rule.waitForIdle()
            rule.onNodeWithText("حذف من الملاحظة").performClick(); rule.waitForIdle()
            shot("files-delete")
            rule.onNodeWithText("حذف").performClick(); rule.waitForIdle(); kotlinx.coroutines.runBlocking { app.store.written() }
        }
        // The other note still has this file.
        delete(pdf.name)
        assertEquals(listOf("p", "p2"), app.store.note(note.id)!!.attachments.map { it.id })
        assertTrue(app.store.fileOf(pdf).exists())
        assertEquals(note.body, app.store.note(note.id)!!.body)
        delete(picture.name)
        assertEquals(listOf("p2"), app.store.note(note.id)!!.attachments.map { it.id })
        assertTrue("data-attachment" !in app.store.note(note.id)!!.body && "Next review" in app.store.note(note.id)!!.text)
        assertTrue("it stays for the earlier version", app.store.fileOf(picture).exists())
        delete("p.png"); delete(pdf.name)
        rule.onNodeWithText("لا توجد مرفقات في ملاحظاتك").assertExists()
        rule.onNodeWithText("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("المرفقات على الهاتف").assertHasNoClickAction()
    }

    private class FakeTape : Tape {
        val did = ArrayList<String>()
        var empty = false
        override fun start(to: File, onFailure: () -> Unit) { did += "start"; to.writeText(if (empty) "" else "sound") }
        override fun pause() { did += "pause" }
        override fun resume() { did += "resume" }
        override fun stop() { did += "stop"; if (empty) throw RuntimeException("stop failed") }
        override fun loudness() = .3f
    }

    @Test fun `a voice recording is made while writing, and played`() {
        val tape = FakeTape(); app.recorder.tape = tape
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        start(); openMeetings()
        row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        tool("إرفاق")
        rule.mainClock.autoAdvance = false // the time on the bar never rests
        fun go() = repeat(5) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); shadowOf(Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(200) }
        tool("إرفاق").performClick(); go(); picture("attach-record")
        rule.onNodeWithText("تسجيل").performClick(); go()
        assertEquals("ask", app.recorder.noteId)
        assertEquals("io.github.mabdulwahed.notati.RecordingService", shadowOf(app).nextStartedService.component!!.className)
        rule.onNodeWithText("يجري التسجيل").assertExists()
        rule.runOnUiThread { editor()!!.text.insert(0, "أثناء التسجيل ") }
        android.os.SystemClock.sleep(65_000); go()
        picture("recording")
        button("إيقاف مؤقت").performClick(); go()
        rule.onNodeWithText("التسجيل متوقف مؤقتاً").assertExists()
        android.os.SystemClock.sleep(60_000); go()
        button("متابعة التسجيل").performClick(); go()
        rule.onNodeWithText("حفظ").performClick(); go(); go()
        assertEquals(listOf("start", "pause", "resume", "stop"), tape.did)
        assertNull(app.recorder.noteId)
        val note = app.store.note("ask")!!
        val att = note.attachments.single()
        assertTrue(att.isSound && att.name.endsWith(".aac") && app.store.fileOf(att).readText() == "sound" && note.text.startsWith("أثناء التسجيل"))
        assertTrue("without the time it was paused", att.json.getValue("duration").toString().toLong() in 65_000L..80_000L)

        org.robolectric.shadows.ShadowMediaPlayer.addMediaInfo(org.robolectric.shadows.util.DataSource.toDataSource(app.store.fileOf(att).path), org.robolectric.shadows.ShadowMediaPlayer.MediaInfo(70_000, 0))
        button("تشغيل").performClick(); go()
        assertTrue(app.player.playing && app.player.id == att.id && app.player.length == 70_000)
        rule.onNodeWithContentDescription("موضع التشغيل").performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }; go()
        picture("playing")
        assertTrue(app.player.position in 29_000..32_000)
        button("إيقاف مؤقت").performClick(); go()
        assertTrue(!app.player.playing)

        // Leaving the note keeps what is being recorded, and a recording without its page goes to its note too.
        tool("إرفاق").performClick(); go(); rule.onNodeWithText("تسجيل").performClick(); go()
        rule.onNodeWithText("اجتماعات").performClick(); go(); go()
        assertEquals(2, app.store.note("ask")!!.attachments.size)
        rule.runOnUiThread { assertTrue(app.recorder.start("en", "a.m4a")); assertTrue(!app.recorder.start("ask", "b.m4a")); assertTrue(app.recorder.finish()) }
        assertEquals(1, app.store.note("en")!!.attachments.size)
        // Nothing was recorded, or it was given up.
        tape.empty = true
        rule.runOnUiThread { app.recorder.start("en", "a.m4a"); assertTrue(!app.recorder.finish()); tape.empty = false; app.recorder.start("en", "a.m4a"); app.recorder.cancel() }
        assertEquals(1, app.store.note("en")!!.attachments.size)
        assertTrue(File(app.filesDir, "recording").list()!!.isEmpty())
    }

    @Test fun `a picture is taken with the camera`() {
        start(); openMeetings()
        val before = app.store.notes.map { it.id }
        fun capture(): Pair<Intent, File> {
            tool("إرفاق").performClick(); rule.waitForIdle()
            shot("attach")
            rule.onNodeWithText("كاميرا").performClick(); rule.waitForIdle()
            val asked = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE, asked.action)
            assertTrue(asked.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
            val to = asked.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT, Uri::class.java)!!
            return asked to File(app.cacheDir, "camera/" + to.lastPathSegment)
        }
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        // Closed without a picture: nothing is added, and the empty note does not stay.
        val (first, _) = capture()
        rule.runOnUiThread { shadowOf(activity).receiveResult(first, android.app.Activity.RESULT_CANCELED, null) }; rule.waitForIdle()
        assertTrue(app.store.notes.single { it.id !in before }.isEmpty)
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
        assertEquals(before, app.store.notes.map { it.id })
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        val (second, file) = capture()
        val note = app.store.notes.single { it.id !in before }
        file.outputStream().use { Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        rule.runOnUiThread { shadowOf(activity).receiveResult(second, android.app.Activity.RESULT_OK, null) }
        val until = System.currentTimeMillis() + 8000
        while (app.store.note(note.id)!!.attachments.isEmpty() && System.currentTimeMillis() < until) { Thread.sleep(50); rule.waitForIdle(); rule.mainClock.advanceTimeBy(700) }
        val att = app.store.note(note.id)!!.attachments.single()
        assertTrue(att.isPicture && att.size > 0 && app.store.fileOf(att).exists())
        assertTrue(editor()!!.doc.lines.any { it.attachment == att.id })
        assertTrue(!file.exists())
        shot("taken")
    }

    @Test fun `an earlier version is read and brought back`() {
        start(); openMeetings()
        val note = app.store.note("ask")!!
        rule.runOnUiThread { app.store.save(note.copy(body = "<p>لا شيء</p>", text = "لا شيء", updatedAt = now())) }
        row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("آخر تعديل", substring = true).performClick()
        until("reading the versions") { rule.onAllNodesWithText("متى نبدأ التجربة", substring = true).fetchSemanticsNodes().isNotEmpty() }
        shot("versions")
        rule.onNodeWithText("متى نبدأ التجربة", substring = true).performClick(); rule.waitForIdle(); shot("version")
        rule.onNodeWithText("استعادة هذه النسخة").performClick(); rule.waitForIdle()
        assertEquals(note.body to note.text, app.store.note("ask")!!.let { it.body to it.text })
        assertEquals("متى نبدأ التجربة؟ ومن يراجع النتائج؟\n", editor()!!.text.toString())
        rule.onNodeWithContentDescription("آخر تعديل", substring = true).performClick()
        until("the text it took the place of") { rule.onAllNodesWithText("لا شيء").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `a word in a PDF finds its note`() {
        val file = File(app.cacheDir, "x.pdf").apply { writeText("%PDF") }
        val att = app.store.adopt(file, "العرض الفني.pdf", "application/pdf")
        app.readPdf = { listOf("الصفحة الأولى", "تفاصيل كثيرة قبل ذلك كله في هذا العرض ثم توريد وتركيب المضخة الغاطسة بقدرة 15 حصاناً مع الضمان") }
        app.store.save(Note("offer", "العرض الفني · واتساب", "", "", "meet", attachments = listOf(att)))
        start()
        rule.onNodeWithText("بحث في الملاحظات").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("مضخه غاطسه")
        until("finding it") { rule.onAllNodesWithText("صفحة 2").fetchSemanticsNodes().isNotEmpty() }
        shot("search-pdf")
        rule.onNodeWithText("العرض الفني · واتساب").assertExists()
        assertTrue(File(app.store.fileOf(att).parentFile, ".text").exists())
        rule.onNode(hasSetTextAction()).performTextReplacement("مضخة غواصة"); rule.waitForIdle()
        until("finding nothing") { rule.onAllNodesWithText("العرض الفني · واتساب").fetchSemanticsNodes().isEmpty() }
    }

    private fun widget(name: String, what: android.widget.RemoteViews, height: Int): View {
        val frame = android.appwidget.AppWidgetHostView(activity).apply { setBackgroundColor(0xff31506b.toInt()) }
        val view = what.apply(activity, frame)
        frame.addView(view, android.widget.FrameLayout.LayoutParams(-1, -1).apply { setMargins(20, 20, 20, 20) })
        frame.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 800, height); shadowOf(Looper.getMainLooper()).idle()
        val picture = android.graphics.Bitmap.createBitmap(800, height, android.graphics.Bitmap.Config.ARGB_8888)
        frame.draw(android.graphics.Canvas(picture))
        File("build/screens/$name.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        return view
    }

    @Test fun `the widgets show the last notes and lead into the app`() {
        start()
        app.prefs.chooseDark(true)
        widget("widget-buttons", buttons(app), 200)
        val list = widget("widget-notes", notes(app), 640).findViewById<android.widget.ListView>(R.id.list)
        assertEquals(5, list.adapter.count)
        app.store.lock("meet", true)
        assertEquals("those of a locked folder stay out", listOf(SAMPLE_TITLE), widgetNotes(app).map { it.title })
        app.store.lock("meet", false); app.prefs.chooseLockApp(true)
        assertTrue(widgetNotes(app).isEmpty())
        app.prefs.chooseLockApp(false)
        // What a press on them opens
        fun press(intent: Intent) { rule.runOnUiThread { org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(activity, "onNewIntent", org.robolectric.util.ReflectionHelpers.ClassParameter.from(Intent::class.java, intent)) }; rule.waitForIdle() }
        press(Wish.intent(app, null).putExtra(Wish.NOTE, "ask"))
        assertEquals("متى نبدأ التجربة؟ ومن يراجع النتائج؟\n", editor()!!.text.toString())
        press(Wish.intent(app, Wish.DRAW)); assertTrue(drawView() != null)
        press(Wish.intent(app, Wish.WRITE)); assertNull(drawView()); assertEquals("\n", editor()!!.text.toString())
    }

    /** Answers for the finger. */
    private fun finger(ok: () -> Boolean): () -> Int {
        var asked = 0
        app.askPhone = { _, _, done -> asked++; done(ok()) }
        shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        return { asked }
    }

    @Test fun `the notes of a locked folder are out of sight until it is opened`() {
        var ok = true
        val asked = finger { ok }
        start()
        row("اجتماعات").performTouchInput { longClick() }; rule.waitForIdle(); shot("folder-menu-lock")
        rule.onNodeWithText("قفل المجلد").performClick(); rule.waitForIdle()
        assertEquals(1 to listOf("meet"), asked() to app.store.folders.filter { it.isLocked }.map { it.id })
        shot("home-locked")
        row("كل الملاحظات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("مهام قبل الإطلاق").assertDoesNotExist()
        rule.onNodeWithText(SAMPLE_TITLE).assertExists()
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        ok = false
        row("اجتماعات").performClick(); rule.waitForIdle(); shot("folder-locked")
        assertEquals("it asks by itself, once", 2, asked())
        ok = true
        rule.onNodeWithText("فتح القفل").performClick(); rule.waitForIdle()
        rule.onNodeWithText("هذا المجلد مقفل").assertDoesNotExist()
        row("مهام قبل الإطلاق").performClick(); rule.waitForIdle()
        ok = false
        rule.runOnUiThread { app.lock.close() }; rule.waitForIdle()
        rule.onNodeWithText("هذا المجلد مقفل").assertExists() // also over an open note
    }

    @Test fun `locks of before they went along are given to the folders`() {
        app.getSharedPreferences("app", android.content.Context.MODE_PRIVATE).edit().putStringSet("lockedFolders", setOf("meet", "elsewhere")).commit()
        start(); rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        assertTrue(app.store.folders.single { it.id == "meet" }.isLocked)
        assertEquals("one that is not here yet is waited for", setOf("elsewhere"), app.prefs.lockedFolders)
        assertTrue("meet" in app.lock.locked(app.store.folders))
    }

    @Test fun `the app locks after it was away, and stays where it was`() {
        var ok = true
        finger { ok }
        start()
        button("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("قفل التطبيق").performScrollTo().performClick(); rule.waitForIdle(); shot("settings-lock")
        assertTrue(app.prefs.lockApp && app.lock.appOpen)
        app.prefs.chooseLockAfter(0); ok = false
        rule.runOnUiThread { app.lock.left(); app.lock.returned() }; rule.waitForIdle(); shot("app-locked")
        rule.onNodeWithText("نوتاتي مقفل").assertExists()
        ok = true
        rule.onNodeWithText("فتح القفل").performClick(); rule.waitForIdle()
        rule.onNodeWithText("نوتاتي مقفل").assertDoesNotExist()
        rule.onNodeWithText("قفل التطبيق").assertExists()
        // For minutes, by the clock
        var now = 0L
        app.prefs.chooseLockAfter(5)
        val lock = Lock(app.prefs, { now }) { _, _, done -> done(true) }
        assertTrue("a start finds it locked", !lock.appOpen)
        lock.openApp(activity); lock.left(); now = 4 * 60_000; lock.returned(); assertTrue(lock.appOpen)
        lock.left(); now += 5 * 60_000; lock.returned(); assertTrue(!lock.appOpen)
    }

    @Test fun `a note is laid out on pages`() {
        start()
        val url = "https://example.org/some/page"
        val note = app.store.notes.first { it.title == SAMPLE_TITLE }
        val long = parseHtml(note.body + "<p>$url</p>" + "<p>سطر طويل يمتد على عرض الصفحة كلها حتى ينزل إلى السطر الذي يليه، ثم يبدأ سطر جديد بعده.</p>".repeat(40)) { id -> note.attachments.any { it.id == id && it.isPicture } }
        val pages = NotePages(app, true, note.title, long, listOf("عقد.pdf"), true) { android.graphics.Bitmap.createBitmap(400, 200, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(0xff88aacc.toInt()) } }
        assertTrue("${pages.pages}", pages.pages.size in 2..4)
        for (i in 0..1) {
            val picture = android.graphics.Bitmap.createBitmap(NotePages.WIDTH * 2, NotePages.HEIGHT * 2, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
            pages.draw(android.graphics.Canvas(picture).apply { scale(2f, 2f) }, i)
            File("build/screens/pdf-$i.png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertEquals(listOf(0..90, 90..190, 190..290, 290..300), pagesOf(listOf(50, 90, 300), 100))
        assertEquals("عرض 1 2.pdf", fileNameOf("عرض 1/2", "x"))
        assertEquals("x.pdf", fileNameOf(" ", "x"))
    }

    @Test fun `a folder moves into another one and to the top`() {
        start()
        app.store.save(Folder("mine", "رحلات", icon = "plane")); rule.waitForIdle()
        fun parent(id: String) = app.store.folders.first { it.id == id }.parentId
        fun choose(name: String) { rule.onAllNodes(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).onFirst().performClick(); rule.waitForIdle() }
        fun menu(name: String) { row(name).performTouchInput { longClick() }; rule.waitForIdle(); rule.onNodeWithText("نقل").performClick(); rule.waitForIdle() }
        menu("اجتماعات"); shot("move-folder")
        choose("شخصي")
        assertEquals("me", parent("meet"))
        assertEquals("meet", app.store.note("tasks")!!.folderId)
        menu("اجتماعات"); choose("بدون مجلد أب")
        assertNull(parent("meet"))
        // Its name is already at the top, and it cannot go into itself.
        row("شخصي").performTouchInput { longClick() }; rule.waitForIdle(); rule.onNodeWithText("نقل").performClick(); rule.waitForIdle()
        rule.onAllNodes(hasText("شخصي") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(0)
        choose("العمل")
        assertEquals("work", parent("me"))
    }

    @Test fun `the inbox has a menu of its own`() {
        start()
        row("الوارد").performTouchInput { longClick() }; rule.waitForIdle()
        shot("inbox-menu")
        rule.onNodeWithText("إعادة تسمية").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextReplacement("بلا مجلد")
        rule.onNodeWithText("حفظ").performClick(); rule.waitForIdle()
        row("بلا مجلد").performClick(); rule.waitForIdle()
        rule.onNodeWithText(SAMPLE_TITLE).assertExists()
    }

    @Test fun `labels are put on a note, a new one and before anything is written`() {
        start(); openMeetings()
        row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        button("إضافة وسم").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("سفر").onLast().performClick()
        rule.onAllNodesWithText("متابعة").onLast().performClick(); rule.waitForIdle()
        shot("labels")
        rule.onAllNodesWithText("سفر").onLast().performClick(); rule.waitForIdle()
        assertEquals(listOf("follow"), app.store.note("ask")!!.labels)
        rule.onNodeWithText("وسم جديد").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction() and hasText("اسم الوسم")).performTextInput("عاجل")
        rule.onNodeWithText("إنشاء").performClick(); rule.waitForIdle()
        assertEquals(listOf("متابعة", "عاجل"), app.store.note("ask")!!.labels.map { id -> app.store.labels.first { it.id == id }.name })
        shot("labelled")
        rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()

        val count = app.store.notes.size
        button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        button("إضافة وسم").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("سفر").onLast().performClick(); rule.waitForIdle()
        assertEquals(count, app.store.notes.size)
        val body = editor()!!
        rule.runOnUiThread { body.text.insert(0, "نص") }
        shot("labels-recent")
        assertEquals("travel", app.prefs.recentLabels.first())
        activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        if (app.store.notes.size == count) { activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        assertEquals(listOf("travel"), app.store.notes.first { it.text == "نص" && !it.trashed }.labels)
    }

    @Test fun `a note that is only looked at does not keep the phone busy`() {
        start()
        button("ملاحظة جديدة").performClick()
        rule.waitForIdle()
        val body = editor()!!
        rule.runOnUiThread { body.requestFocus() }
        rule.waitForIdle()
        var layouts = 0
        rule.runOnUiThread { body.viewTreeObserver.addOnGlobalLayoutListener { layouts++ } }
        repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        assertTrue("$layouts layouts in 3 seconds", layouts < 3)
    }

    @Test fun `folders are made, folded and deleted`() {
        start(); shot("home")
        rule.onNodeWithText("مجلد جديد").performClick()
        val name = rule.onNode(hasSetTextAction())
        name.performTextInput("العمل")
        rule.onNodeWithText("هذا الاسم مستخدم.").assertExists()
        rule.onNodeWithText("إنشاء").assertIsNotEnabled()
        name.performTextReplacement("قراءة")
        button("star").performClick()
        shot("new-folder")
        rule.onNodeWithText("إنشاء").performClick(); rule.waitForIdle()
        assertEquals("star", app.store.folders.first { it.name == "قراءة" }.icon)
        rule.onAllNodesWithContentDescription("طي المجلد").onFirst().performClick()
        rule.waitForIdle()
        assertEquals(1, app.prefs.folded.size)
        app.prefs.toggleFolded(app.prefs.folded.first())

        row("العمل").performTouchInput { longClick() }
        shot("folder-menu")
        rule.onNodeWithText("حذف").performClick()
        shot("folder-delete")
        rule.onNodeWithText("حذف").performClick(); rule.waitForIdle()
        assertNull(app.store.folders.first { it.id == "meet" }.parentId)
        assertTrue(app.store.folders.none { it.id == "work" })
    }

    private fun menu(name: String) { button("خيارات الملاحظة").assertHeightIsAtLeast(48.dp).performClick(); rule.waitForIdle(); rule.onNodeWithText(name).performClick(); rule.waitForIdle() }

    @Test @Config(qualifiers = "ar-w384dp-h820dp-night-xhdpi")
    fun `the menu of a note colours, copies and archives it, and puts it in quick access`() {
        app.prefs.chooseDark(true)
        val note = pictured()
        app.reminders // as when the app runs
        app.store.save(note.remind(Reminder(java.time.LocalDateTime.now().plusDays(1))))
        start(); openMeetings()
        rule.onNodeWithText(note.title).performClick(); rule.waitForIdle(); Thread.sleep(300); shot("bar-reading")
        button("خيارات الملاحظة").performClick(); shot("note-menu")
        rule.onNodeWithText("مشاركة").assertDoesNotExist() // it has its button above
        button("أخضر").performClick(); shot("note-menu-green")
        assertEquals("green", app.store.note(note.id)!!.color)
        rule.onNodeWithText("إضافة إلى الوصول السريع").performClick(); rule.waitForIdle()
        assertTrue(app.store.note(note.id)!!.quick)
        shot("note-quick")
        rule.onNodeWithText("تراجع").performClick(); rule.waitForIdle()
        assertTrue(!app.store.note(note.id)!!.quick)
        menu("إضافة إلى الوصول السريع")

        menu("إنشاء نسخة"); shot("note-copy")
        val copy = app.store.notes.single { it.title == note.title + " (نسخة)" }
        assertEquals(app.store.note(note.id)!!.run { listOf(body, attachments, labels, folderId, color) }, copy.run { listOf(body, attachments, labels, folderId, color) })
        assertEquals(null, copy.reminder)
        // Without the first note, the copy still has the files of both.
        rule.runOnUiThread { app.store.deleteForever(listOf(app.store.note(note.id)!!)) }
        kotlinx.coroutines.runBlocking { app.store.written() }
        assertTrue(app.store.fileOf(copy.attachments[0]).exists())
        menu("أرشفة")
        assertTrue(app.store.note(copy.id)!!.archived)
        button("الترتيب").assertExists() // back in the folder
    }

    @Test fun `a note is shared from its menu while it is written`() {
        val note = pictured(); start(); openMeetings(); rule.onNodeWithText(note.title).performClick(); rule.waitForIdle()
        rule.runOnUiThread { editor()!!.requestFocus() }; shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle()
        button("تراجع").assertExists()
        button("خيارات الملاحظة").performClick(); rule.waitForIdle(); shot("note-menu-writing")
        row("مشاركة").assertExists() // the PDF itself is made in smoke-test.py: Robolectric has none
    }

    @Test fun `an empty note is deleted from its page like any other`() {
        app.store.save(Note("blank", createdAt = now()))
        start(); row("كل الملاحظات").performClick(); rule.waitForIdle()
        row("بلا عنوان").performClick(); rule.waitForIdle()
        menu("حذف")
        assertTrue(app.store.note("blank")!!.trashed)
        rule.onNodeWithText("بلا عنوان").assertDoesNotExist()
        rule.onNodeWithText("تراجع").performClick(); rule.waitForIdle()
        assertTrue(!app.store.note("blank")!!.trashed)
    }

    @Test fun `a new note is stored before a picture or file is chosen for it, and does not stay without one`() {
        val before = app.store.notes.map { it.id }.toSet()
        start(); openMeetings()
        for (kind in listOf("صورة", "ملف")) {
            button("ملاحظة جديدة").performClick(); rule.waitForIdle()
            assertEquals(before, app.store.notes.map { it.id }.toSet())
            tool("إرفاق").performClick(); rule.waitForIdle()
            rule.onNodeWithText(kind).performClick(); rule.waitForIdle()
            val asked = shadowOf(activity).nextStartedActivityForResult.intent
            assertEquals(before.size + 1, app.store.notes.size)
            rule.runOnUiThread { shadowOf(activity).receiveResult(asked, android.app.Activity.RESULT_CANCELED, null) }; rule.waitForIdle()
            rule.onNodeWithText("اجتماعات").performClick(); rule.waitForIdle()
            assertEquals(before, app.store.notes.map { it.id }.toSet())
        }
    }

    @Test fun `a picture that was deleted comes back with an earlier version`() {
        val note = pictured()
        start(); openMeetings(); rule.onNodeWithText(note.title).performClick(); rule.waitForIdle()
        val picture = note.attachments.first { it.isPicture }
        fun versions() { rule.onNodeWithContentDescription("آخر تعديل", substring = true).performClick(); rule.waitForIdle() }
        Thread.sleep(300); holdPicture(picture.id)
        rule.onNodeWithText("حذف من الملاحظة").performClick(); rule.waitForIdle(); rule.onNodeWithText("حذف").performClick(); rule.waitForIdle()
        versions()
        assertTrue(app.store.note(note.id)!!.attachments.none { it.id == picture.id })
        until("reading the versions") { rule.onAllNodesWithText("اعتماد التصميم", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("اعتماد التصميم", substring = true).onLast().performClick(); rule.waitForIdle(); Thread.sleep(300); shot("version-picture")
        rule.onNodeWithText("استعادة هذه النسخة").performClick(); rule.waitForIdle()
        assertTrue(app.store.note(note.id)!!.attachments.any { it.id == picture.id })
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); kotlinx.coroutines.runBlocking { app.store.written() }
        assertTrue(app.store.fileOf(picture).exists())
    }

    @Test fun `another account is told of the files that only the one before has`() {
        val cloud = io.github.mabdulwahed.notati.sync.FakeDrive()
        app.drive = { cloud }
        val note = pictured()
        fun signIn(id: String) = app.getSharedPreferences("auth", 0).edit().putString("refresh", "r").putString("access", "a").putLong("until", Long.MAX_VALUE).putString("id", id).commit()
        signIn("me"); start(); app.sync.sync()
        until("sending") { app.store.note(note.id)!!.attachments.first { it.isPicture }.uploaded && app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        app.store.fileOf(note.attachments.first { it.isPicture }).delete()
        rule.runOnUiThread { app.sync.signOut() }; signIn("other"); app.sync.sync()
        until("the question") { rule.onAllNodesWithText("هذا حساب آخر").fetchSemanticsNodes().isNotEmpty() }
        shot("other-account")
        rule.onNodeWithText("إلغاء").performClick(); rule.waitForIdle()
        assertTrue(!app.sync.signedIn); rule.onNodeWithText("هذا حساب آخر").assertDoesNotExist()
        signIn("other"); app.sync.sync()
        until("the question") { rule.onAllNodesWithText("هذا حساب آخر").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("متابعة بالحساب الجديد").performClick()
        until("syncing") { app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        assertTrue(app.sync.signedIn)
    }

    @Test fun `the yellow can be read, on it and in it`() {
        fun contrast(a: Ink, b: Ink) = listOf(a, b).map { it.luminance() }.sorted().let { (dark, light) -> (light + .05f) / (dark + .05f) }
        for (c in listOf(Light, Dark)) {
            fun over(back: Ink) = c.soft.compositeOver(back)
            assertTrue(contrast(c.onFill, c.fill) >= 4.5)
            for (back in listOf(c.page, c.card, over(c.page), over(c.card)) + NOTE_COLORS.keys.map { c.note(it, true) }) assertTrue("$back", contrast(c.accent, back) >= 4.5)
        }
    }

    @Test fun `an empty new note does not stay behind when a widget opens another`() {
        val before = app.store.notes.map { it.id }.toSet()
        start(); button("ملاحظة جديدة").performClick(); rule.waitForIdle()
        // As before the camera opens, or a recording starts
        rule.runOnUiThread { app.store.save(Note(app.getSharedPreferences("app", 0).getString("openedNote", null)!!)) }
        rule.waitForIdle()
        assertEquals(before.size + 1, app.store.notes.size)
        rule.runOnUiThread { android.app.Instrumentation().callActivityOnNewIntent(activity, Wish.intent(activity, Wish.WRITE)) }
        rule.waitForIdle(); Thread.sleep(400); rule.waitForIdle()
        assertEquals(before, app.store.notes.map { it.id }.toSet())
    }

    @Test fun `notes are put in quick access from the list`() {
        start(); openMeetings()
        row("أسئلة لاجتماع الأحد").performTouchInput { longClick() }
        row("Design review notes").performClick(); shot("selected")
        button("إضافة إلى الوصول السريع").performClick(); rule.waitForIdle()
        assertEquals(setOf("ask", "en"), app.store.notes.filter { it.quick }.map { it.id }.toSet())
    }

    @Test @Config(qualifiers = "ar-w384dp-h820dp-night-xhdpi")
    fun `undo and redo are at the top while writing`() {
        app.prefs.chooseDark(true)
        start(); openMeetings(); row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        rule.onAllNodesWithContentDescription("إعادة").assertCountEquals(0)
        val body = editor()!!
        rule.runOnUiThread { body.requestFocus(); body.setSelection(0) }; rule.waitForIdle()
        button("مشاركة").assertDoesNotExist()
        button("تراجع").assertIsNotEnabled()
        rule.runOnUiThread { body.text!!.insert(0, "كلمة ") }; rule.waitForIdle(); shot("bar-writing")
        button("تراجع").performClick(); rule.waitForIdle()
        assertTrue(!body.doc.text.startsWith("كلمة"))
        button("إعادة").performClick(); rule.waitForIdle()
        assertTrue(body.doc.text.startsWith("كلمة"))
        rule.runOnUiThread { (body.parent.parent as View).requestFocus() }; rule.waitForIdle()
        button("مشاركة").assertExists()
    }

    /** Opens a long note of last year: its date and its count of words are on one line, and a touch shows its letters instead. */
    private fun longNote(name: String, row: String, words: String, letters: String) {
        val text = List(12480) { "word" }.joinToString(" ")
        rule.runOnUiThread { app.store.save(app.store.note("ask")!!.copy(body = "<p>$text</p>", text = text, updatedAt = "2025-09-25T09:45:00Z"), touch = false) }
        start(); row(row).performClick(); rule.waitForIdle(); row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle(); shot(name)
        fun line(text: String) = ArrayList<androidx.compose.ui.text.TextLayoutResult>().also { found ->
            rule.onNodeWithText(text, substring = true, useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(found) }
        }.single().also { assertEquals(1, it.lineCount) }
        line("2025")
        assertTrue("the count is whole", !line(words).isLineEllipsized(0))
        rule.onAllNodesWithText(letters).assertCountEquals(0)
        rule.onNodeWithText(words).performClick(); rule.waitForIdle(); shot("$name-letters")
        line("2025")
        assertTrue("the count is whole", !line(letters).isLineEllipsized(0))
        rule.onNodeWithText(letters).performClick(); rule.waitForIdle()
        rule.onNodeWithText(words).assertExists()
    }

    @Test @Config(qualifiers = "ar-w384dp-h820dp-night-xhdpi", fontScale = 1.18f)
    fun `a long note has its date and words on one line`() { app.prefs.chooseDark(true); longNote("words", "اجتماعات", "12480 كلمة", "62399 حرفًا") }

    @Test @Config(qualifiers = "ar-w384dp-h820dp-night-xhdpi", fontScale = 1.8f)
    fun `a large font leaves the date and words on one line`() { app.prefs.chooseDark(true); longNote("words-large", "اجتماعات", "12480 كلمة", "62399 حرفًا") }

    @Test @Config(qualifiers = "en-w384dp-h820dp-xhdpi", fontScale = 1.18f)
    fun `the count of words in English`() { app.prefs.chooseEnglish(true); longNote("words-en", "اجتماعات", "12480 words", "62399 characters") }

    @Test fun `a task is ticked on its card, and that can be undone`() {
        val before = pictured()
        start(); openMeetings(); shot("tasks-on-cards")
        button("تجربة المزامنة").performClick(); rule.waitForIdle(); shot("task-ticked")
        fun done() = contentsOf(app.store.note("tasks")!!).tasks.filter { it.done }.map { it.text }
        assertEquals(listOf("كتابة الخطة", "تجربة المزامنة").sorted(), done().sorted())
        rule.onNodeWithText("تراجع").performClick(); rule.waitForIdle()
        assertEquals(listOf("كتابة الخطة"), done())
        button("إرسال صور الشاشات").performClick(); rule.waitForIdle()
        val after = app.store.note(before.id)!!
        assertTrue(!after.hasOpenTask)
        assertEquals("the picture stays in its place", parseHtml(before.body).lines.map { it.attachment }, parseHtml(after.body).lines.map { it.attachment })
        assertEquals(before.attachments, after.attachments)
        // While notes are chosen, a touch chooses.
        row("Design review notes").performTouchInput { longClick() }; rule.waitForIdle()
        button("تجربة المزامنة").assertDoesNotExist()
    }

    @Test fun `notes are archived, deleted, restored and moved`() {
        pictured()
        start(); row("العمل").performClick(); shot("folder"); openMeetings()
        val until = System.currentTimeMillis() + 5000
        while (rule.onAllNodesWithContentDescription("صورة في الملاحظة").fetchSemanticsNodes().isEmpty() && System.currentTimeMillis() < until) { Thread.sleep(50); rule.waitForIdle() }
        rule.onNodeWithContentDescription("صورة في الملاحظة").assertExists()
        shot("notes")
        button("عرض شبكي").performClick(); shot("grid")
        rule.onNodeWithContentDescription("الملفات المرفقة").assertExists()
        button("عرض كقائمة").performClick()
        button("الترتيب").performClick(); shot("sort")
        rule.onNodeWithText("العنوان").performClick()

        row("أسئلة لاجتماع الأحد").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue(app.store.note("ask")!!.archived)
        shot("archived")
        rule.onNodeWithText("تراجع").performClick(); rule.waitForIdle()
        assertTrue(!app.store.note("ask")!!.archived)

        row("أسئلة لاجتماع الأحد").performTouchInput { longClick() }
        row("Design review notes").performClick()
        shot("selected")
        button("لون الملاحظة").performClick(); shot("color")
        button("وردي").performClick(); rule.waitForIdle()
        assertEquals("pink", app.store.note("en")!!.color)
        row("Design review notes").performTouchInput { longClick() }
        button("نقل إلى مجلد").performClick(); shot("move")
        shot("move"); rule.onAllNodes(hasText("رحلات")).onLast().performClick(); rule.waitForIdle()
        assertEquals("trips", app.store.note("en")!!.folderId)

        shot("moved")
        row("مهام قبل الإطلاق").performTouchInput { click(topCenter + androidx.compose.ui.geometry.Offset(0f, 20f)) } // the rest is under the message
        rule.waitForIdle()
        button("خيارات الملاحظة").performClick(); rule.waitForIdle()
        rule.onNodeWithText("حذف").performClick(); rule.waitForIdle()
        assertTrue(app.store.note("tasks")!!.trashed)
        rule.onNodeWithText("نوتاتي").performClick()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("المحذوفة مؤخراً"))
        shot("home-end")
        row("المحذوفة مؤخراً").performClick(); shot("trash")
        row("مهام قبل الإطلاق").performClick(); rule.waitForIdle(); shot("trashed-note")
        val body = editor()!!
        val text = body.doc
        rule.runOnUiThread { body.requestFocus(); body.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DEL)); body.onTextContextMenuItem(android.R.id.cut) }
        assertEquals(text, body.doc)
        button("استعادة").performClick(); rule.waitForIdle()
        assertTrue(!app.store.note("tasks")!!.trashed)
    }

    @Test @Config(qualifiers = "en-w400dp-h840dp-xhdpi") // the phone in English
    fun `search finds words and narrows by label`() {
        pictured()
        start()
        rule.onNodeWithText("بحث في الملاحظات").performClick()
        shot("search-empty")
        rule.onNode(hasSetTextAction()).performTextInput("اجتماع")
        rule.waitUntil(5000) { rule.onAllNodesWithText("محذوفة").fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithText("أسئلة لاجتماع الأحد").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("5 ملاحظات").assertExists()
        shot("search")
        rule.onNodeWithText("الوسم").performClick(); rule.waitForIdle()
        rule.onAllNodes(hasText("سفر")).onLast().performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("أسئلة لاجتماع الأحد").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Design review notes").assertExists()
    }

    @Test @Config(qualifiers = "ar-w840dp-h300dp-night-xhdpi") // the phone on its side
    fun `the search field leaves with the page when a column of the grid is empty`() {
        val long = (1..8).joinToString("\n") { "سطر من الملاحظة" }
        app.store.save(listOf("ask", "en", "show").map { app.store.note(it)!!.copy(folderId = "trips", text = long) })
        start(); rule.onNode(hasScrollAction()).performScrollToNode(hasText("رحلات")); row("رحلات").performClick(); rule.waitForIdle()
        button("عرض شبكي").performClick(); rule.waitForIdle()
        shot("wide")
        val card = rule.onNodeWithText("Design review notes")
        val field = rule.onNodeWithText("بحث في الملاحظات")
        val apart = card.getUnclippedBoundsInRoot().top - field.getUnclippedBoundsInRoot().top
        // To the end, half the way back, to the end again and back to the top
        for ((part, moves) in listOf(24 to -90f, 6 to 90f, 12 to -90f, 30 to 90f).withIndex()) repeat(moves.first) { step ->
            rule.onNode(hasScrollAction()).performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(0f, moves.second)); up() }
            rule.waitForIdle()
            if (field.isDisplayed() && card.isDisplayed()) assertEquals("part $part step $step", apart.value, (card.getUnclippedBoundsInRoot().top - field.getUnclippedBoundsInRoot().top).value, 1f)
            if (part == 0 && step == 23) { shot("wide-scrolled"); field.assertIsNotDisplayed(); assertTrue("the end is reached", card.getUnclippedBoundsInRoot().bottom.value < 200) }
        }
        field.assertIsDisplayed()
    }

    @Test @Config(qualifiers = "ar-w400dp-h840dp-night-xhdpi")
    fun `a list of all notes says the folder of each`() {
        pictured(); start()
        rule.onNodeWithText("كل الملاحظات").performClick(); rule.waitForIdle(); shot("all-notes")
        assertTrue(rule.onAllNodesWithText("اجتماعات").fetchSemanticsNodes().isNotEmpty())
        button("عرض شبكي").performClick(); rule.waitForIdle(); shot("all-grid")
        rule.onNodeWithText("نوتاتي").performClick(); rule.waitForIdle()
        openMeetings()
        assertEquals("its own list has it as the title alone, and in the path", 2, rule.onAllNodesWithText("اجتماعات").fetchSemanticsNodes().size)
    }

    @Test @Config(qualifiers = "ar-w400dp-h840dp-night-xhdpi")
    fun `dark`() {
        val note = pictured()
        start(); shot("home-dark"); openMeetings(); shot("notes-dark")
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500); shot("note-dark")
    }

    /** Waits for work on other threads. */
    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!done()) { rule.waitForIdle(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(5); check(System.currentTimeMillis() < end) { "$what did not happen" } }
        rule.waitForIdle()
    }

    @Test fun `signing in syncs, the cloud shows how it stands, and an open note follows OneDrive`() {
        val cloud = io.github.mabdulwahed.notati.sync.FakeDrive()
        app.drive = { cloud }
        start()
        button("المزامنة متوقفة").performClick(); shot("22 signed out")
        rule.onNodeWithText("تسجيل الدخول بحساب Microsoft").performClick()
        assertEquals("login.microsoftonline.com", shadowOf(activity).nextStartedActivity.data!!.host)
        // As if the browser had come back
        app.getSharedPreferences("auth", 0).edit().putString("refresh", "r").putString("access", "a").putLong("until", Long.MAX_VALUE).putString("id", "me").putString("email", "name@example.com").commit()
        app.sync.sync()
        until("syncing") { app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        assertEquals(5, cloud.files.values.count { it.path.startsWith("notes/") })
        shot("23 signed in")
        rule.onNodeWithText("الملفات الكبيرة عبر Wi-Fi فقط").performClick(); assertTrue(!app.prefs.wifiOnly)
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        until("the rest") { app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        shot("24 synced"); button("تمت المزامنة").assertExists()

        val there = Note(newKey(), "ملاحظة مشتركة", "<p>نص</p>", "نص", "meet")
        app.store.save(there)
        openMeetings(); row("ملاحظة مشتركة").performClick(); rule.waitForIdle()
        until("sending it") { cloud.files.values.any { there.id in it.path } && app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        cloud.write("notes/${there.id}.json", there.copy(body = "<p>كُتب من هاتف آخر</p>", text = "كُتب من هاتف آخر", updatedAt = Instant.now().plusSeconds(5).toString()).toJson(), null)
        app.sync.sync()
        until("the new text") { editor()?.text.toString().contains("هاتف آخر") }
        cloud.offline = true; app.sync.sync()
        until("the failure") { app.sync.state != io.github.mabdulwahed.notati.sync.SyncState.SYNCING }
        rule.runOnUiThread { repeat(2) { activity.onBackPressedDispatcher.onBackPressed() } }; rule.waitForIdle()
        shot("25 not synced")

        // Out of view, Android goes on with it.
        val jobs = app.getSystemService(android.app.job.JobScheduler::class.java)
        assertEquals(0, jobs.allPendingJobs.size)
        app.store.save(there.copy(title = "كُتبت قبل الخروج", updatedAt = now()))
        app.syncAway()
        assertEquals(android.app.job.JobInfo.NETWORK_TYPE_ANY, jobs.allPendingJobs.single().networkType)
        until("the failure") { app.sync.state != io.github.mabdulwahed.notati.sync.SyncState.SYNCING }
        cloud.spoil("notes/${newKey()}.json", "<html>"); cloud.offline = false
        val service = org.robolectric.Robolectric.setupService(io.github.mabdulwahed.notati.sync.SyncJob::class.java)
        service.onBind(Intent())
        val params = Class.forName("sun.misc.Unsafe").let { u -> u.getMethod("allocateInstance", Class::class.java).invoke(u.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null), android.app.job.JobParameters::class.java) } as android.app.job.JobParameters
        assertTrue(service.onStartJob(params))
        until("the job") { cloud.files.values.any { "كُتبت قبل الخروج" in it.bytes.decodeToString() } && app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        assertTrue(kotlinx.coroutines.runBlocking { app.sync.finish() })

        assertEquals(1, app.sync.broken.size)
        rule.onNodeWithText("نوتاتي").performClick(); rule.waitForIdle()
        button("تمت المزامنة إلا بعض الملفات").assertExists()
        button("الإعدادات").performClick(); shot("26 broken")
        rule.onNodeWithText("تعذّرت قراءة ملف ملاحظة واحد", substring = true).assertExists()
    }

    @Test fun `after an error the app offers its report once, without what the error says`() {
        fun wrong() { app.crashes.keep(IllegalStateException("نص من ملاحظة", IOException("سر"))) }
        wrong()
        start(); shot("crash")
        rule.onNodeWithText("مشاركة التقرير").performClick(); rule.waitForIdle()
        val sent = shadowOf(activity).nextStartedActivity.let { androidx.core.content.IntentCompat.getParcelableExtra(it, Intent.EXTRA_INTENT, Intent::class.java)!!.getStringExtra(Intent.EXTRA_TEXT)!! }
        assertTrue(sent, "IllegalStateException" in sent && "Caused by: java.io.IOException" in sent && "ScreensTest" in sent && "نص" !in sent && "سر" !in sent)
        rule.onNodeWithText("مشاركة التقرير").assertDoesNotExist()
        assertTrue(!app.crashes.isNew)
        wrong(); assertTrue(app.crashes.isNew)
    }

    @Test fun `pictures leave the phone on a press, and come back when their note is opened`() {
        val cloud = io.github.mabdulwahed.notati.sync.FakeDrive()
        app.drive = { cloud }
        val note = pictured()
        val picture = note.attachments.first { it.isPicture }
        app.getSharedPreferences("auth", 0).edit().putString("refresh", "r").putString("access", "a").putLong("until", Long.MAX_VALUE).putString("id", "me").putString("email", "name@example.com").commit()
        app.prefs.chooseWifiOnly(false)
        start()
        app.sync.sync()
        until("sending") { app.store.note(note.id)!!.attachments.first { it.id == picture.id }.uploaded && app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        val size = app.store.fileOf(picture).length()
        button("الإعدادات").performClick(); rule.waitForIdle()
        until("measuring") { rule.onAllNodesWithText("تفريغ المساحة").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("إزالة غير المستخدم").performScrollTo().performClick(); rule.waitForIdle(); shot("free-sizes")
        rule.onNodeWithText("أكبر من 25 م.ب").performClick(); rule.waitForIdle(); assertEquals(25, app.prefs.keepUnder)
        rule.onNodeWithText("تفريغ المساحة").performScrollTo(); shot("free")
        rule.onNodeWithText("تفريغ المساحة").performClick(); rule.waitForIdle(); shot("free-confirm")
        rule.onNodeWithText("إزالة من الهاتف").performClick()
        until("removing") { !app.store.fileOf(picture).exists() && !app.sync.freeing }
        assertTrue("there is a small one to show", app.store.shownFile(picture).exists())
        app.sync.sync(); until("syncing") { app.sync.state == io.github.mabdulwahed.notati.sync.SyncState.SYNCED }
        assertTrue("it stays away", !app.store.fileOf(picture).exists())
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        OpenNote.cache.evictAll() // other tests have the same picture
        openMeetings(); rule.onNodeWithText(note.title).performClick()
        until("coming back") { app.store.fileOf(picture).length() == size }
        until("it is whole") { !app.store.isFreed(picture) }
        shot("free-back")
    }

    private fun drawView(v: View = activity.window.decorView): DrawView? = v as? DrawView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { drawView(g.getChildAt(it)) } }
    private fun sketchLine(vararg at: Pair<Float, Float>) = rule.waitForIdle().also { rule.runOnUiThread {
        val v = drawView()!!
        fun event(action: Int, p: Pair<Float, Float>, i: Int) = android.view.MotionEvent.obtain(0, 0, action, 1, arrayOf(android.view.MotionEvent.PointerProperties().apply { id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS }),
            arrayOf(android.view.MotionEvent.PointerCoords().apply { x = p.first * v.width / 400; y = p.second * v.width / 400; pressure = .35f + .35f * kotlin.math.sin(i / 6f) }), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0).let { v.onTouchEvent(it) }
        event(0, at.first(), 0); at.forEachIndexed { i, p -> event(2, p, i) }; event(1, at.last(), 0)
    } }
    private fun curve(n: Int, of: (Float) -> Pair<Float, Float>) = Array(n) { of(it / (n - 1f)) }

    @Test fun `a drawing goes into the text, and a tap opens it again`() {
        start(); openMeetings(); row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        shot("30 toolbar")
        tool("إرفاق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("رسم").performClick(); shot("31 empty drawing")
        val wave = { t: Float -> 40 + 300 * t to 90 + 30 * kotlin.math.sin(t * 25f) }
        sketchLine(*curve(120, wave))
        button("أحمر").performClick(); button("عريض").performClick()
        sketchLine(*curve(90) { t -> 200 + 70 * kotlin.math.cos(t * 6.4f) to 230 + 50 * kotlin.math.sin(t * 6.4f) })
        button("قلم تظليل").performClick()
        sketchLine(*curve(30) { t -> 50 + 280 * t to 95f })
        shot("32 drawing")
        button("تحديد").performClick(); sketchLine(110f to 160f, 300f to 160f, 300f to 300f, 110f to 300f); shot("33 selected")
        rule.onNodeWithText("تم").performClick()
        val id = app.store.notes.single { it.title == "أسئلة لاجتماع الأحد" }.id
        fun drawings() = app.store.note(id)!!.attachments.filter { it.isDrawing }
        until("storing it") { drawings().size == 1 }
        rule.runOnUiThread { app.prefs.chooseDark(true) }; assertNull(drawView()); shot("34 in the note")
        val first = drawings().single()
        assertEquals(3, readDrawing(app.store.fileOf(first))!!.size)
        assertTrue(first.id in app.store.note(id)!!.body)

        // A pen that draws on it goes on with the drawing. Android would make letters of it.
        fun pen(vararg at: Pair<Int, Float>, y: (NoteEditText) -> Float) = rule.runOnUiThread {
            val e = editor()!!
            for ((action, x) in at) e.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, action, 1, arrayOf(android.view.MotionEvent.PointerProperties().apply { this.id = 0; toolType = android.view.MotionEvent.TOOL_TYPE_STYLUS }),
                arrayOf(android.view.MotionEvent.PointerCoords().apply { this.x = x; this.y = y(e) }), 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_STYLUS, 0))
        }
        pen(0 to 300f, 2 to 400f, 1 to 400f) { 20f }; rule.waitForIdle()
        assertNull("in the text it still writes", drawView()); assertTrue(editor()!!.isEnabled)
        pen(0 to 300f) { it.height / 2f }; assertTrue(!editor()!!.isEnabled)
        pen(2 to 400f, 1 to 400f) { it.height / 2f }
        until("opening it") { drawView() != null }
        shot("35 again")
        button("ممحاة").performClick(); sketchLine(20f to 90f, 380f to 90f)
        // Leaving the app stores it as well.
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        until("storing it again") { drawings().singleOrNull()?.id.let { it != null && it != first.id } }
        assertTrue(drawings().single().id in app.store.note(id)!!.body && first.id !in app.store.note(id)!!.body)
    }

    @Test fun `pulling the pen out of the phone opens a page to draw on`() {
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "samsung")
        fun pen(inside: Boolean) { app.sendBroadcast(Intent("com.samsung.pen.INSERT").putExtra("penInsert", inside)); shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle() }
        start(); pen(false); assertNull(drawView())
        openMeetings(); row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        pen(false); assertTrue(drawView() != null)
        pen(true); assertNull("nothing was drawn", drawView())
        rule.runOnUiThread { app.prefs.choosePenOpens(false) }; rule.waitForIdle()
        pen(false); assertNull(drawView())
    }

    @Test fun `a page starts from its top when it is opened again`() {
        val scenario = ActivityScenario.launch(NotatiActivity::class.java).onActivity { activity = it }; rule.waitForIdle()
        button("الإعدادات").performClick()
        rule.onNodeWithText("رخص الخطوط").performScrollTo(); rule.onNodeWithText("تسجيل الدخول بحساب Microsoft").assertIsNotDisplayed()
        // Another app is opened meanwhile, and all pages are kept for coming back.
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        rule.runOnUiThread { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(activity, android.os.Bundle()) }
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); rule.waitForIdle()
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        button("الإعدادات").performClick(); rule.waitForIdle()
        rule.onNodeWithText("تسجيل الدخول بحساب Microsoft").assertIsDisplayed()
    }

    @Test fun `a note links to another, which says so`() {
        start(); openMeetings()
        row("أفكار العرض الربعي").performClick(); rule.waitForIdle()
        rule.runOnUiThread { editor()!!.run { requestFocus(); setSelection(doc.text.length) } }
        tool("التنسيق").performClick(); rule.waitForIdle()
        button("ربط بملاحظة").performClick(); rule.waitForIdle(); shot("link-picker")
        rule.onAllNodes(hasText("أفكار العرض الربعي") and hasClickAction()).assertCountEquals(0)
        button("بحث في الملاحظات").performTextInput("اسئله"); rule.waitForIdle(); shot("link-picker-search")
        rule.onAllNodes(hasText("أسئلة لاجتماع الأحد") and hasClickAction()).onLast().performClick(); rule.waitForIdle()
        rule.runOnUiThread { editor()!!.edit { d, _, _ -> d.enter(d.text.length) } }
        rule.runOnUiThread { editor()!!.edit { d, _, b -> d.insertNoteLink("en", "Design review notes", b) } }
        rule.runOnUiThread { editor()!!.edit { d, _, _ -> d.enter(d.text.length) } }; Thread.sleep(700); rule.waitForIdle()
        shot("linked-note")
        assertTrue(app.store.note("show")!!.body, noteHref("ask") in app.store.note("show")!!.body)

        rule.runOnUiThread { editor()!!.onOpenLink(noteHref("ask")) }; rule.waitForIdle(); Thread.sleep(300); shot("mentioned")
        rule.onNodeWithText("مذكورة في").assertExists()
        assertTrue("a button names the note one came from", rule.onAllNodes(hasContentDescription("أفكار العرض الربعي", substring = true) or hasText("أفكار العرض الربعي")).fetchSemanticsNodes().any { it.boundsInRoot.top < 200 })
        // Its name follows, and what was deleted can be brought back from the link.
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed(); app.store.save(app.store.note("ask")!!.copy(title = "أسئلة الاثنين")) }; rule.waitForIdle(); Thread.sleep(300)
        assertTrue(editor()!!.doc.text, "أسئلة الاثنين" in editor()!!.doc.text)
        rule.runOnUiThread { app.store.save(listOf("ask", "en").map { app.store.note(it)!!.copy(trashed = true, trashedAt = now()) }) }; rule.waitForIdle(); shot("linked-trashed")
        rule.runOnUiThread { editor()!!.onOpenLink(noteHref("ask")) }; rule.waitForIdle(); shot("linked-trashed-sheet")
        row("استعادة").performClick(); rule.waitForIdle()
        assertTrue(!app.store.note("ask")!!.trashed)
        rule.runOnUiThread { editor()!!.onRestoreNote("en") }; rule.waitForIdle()
        assertTrue(!app.store.note("en")!!.trashed)
        rule.runOnUiThread { editor()!!.onHoldLink(editor()!!.doc.noteLinks[0]) }; rule.waitForIdle(); shot("note-link-menu")
        row("إزالة الربط وإبقاء الاسم").performClick(); rule.waitForIdle()
        assertEquals(1, editor()!!.doc.noteLinks.size)
    }

    @Test fun `the name of a locked note is nowhere to be seen`() {
        app.store.save(Note("from", "تقرير", """<p>انظر <a href="${noteHref("ask")}">أسئلة لاجتماع الأحد</a> قبل البدء</p><p><a href="${noteHref("en")}">Design review notes</a></p>""", "انظر أسئلة لاجتماع الأحد قبل البدء\nDesign review notes"))
        app.store.save(app.store.note("ask")!!.copy(body = """<p><a href="${noteHref("from")}">تقرير</a></p>""", text = "تقرير"))
        app.askPhone = { _, _, done -> done(true) }
        app.store.lock("meet", true)
        start(); row("كل الملاحظات").performClick(); rule.waitForIdle(); shot("locked-in-list")
        rule.onAllNodes(hasText("أسئلة لاجتماع الأحد", substring = true)).assertCountEquals(0)
        row("تقرير").performClick(); rule.waitForIdle(); Thread.sleep(300); shot("linked-locked")
        assertEquals("انظر ملاحظة مقفلة قبل البدء\nملاحظة مقفلة", editor()!!.doc.text)
        rule.onAllNodes(hasText("مذكورة في")).assertCountEquals(0)
        rule.runOnUiThread { app.lock.openFolders(activity) }; rule.waitForIdle(); Thread.sleep(300); rule.waitForIdle()
        assertEquals("انظر أسئلة لاجتماع الأحد قبل البدء\nDesign review notes", editor()!!.doc.text)
        rule.onNodeWithText("مذكورة في").assertExists()
    }

    private val notifications get() = shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
    private val alarms get() = shadowOf(app.getSystemService(android.app.AlarmManager::class.java))

    @Test fun `a reminder rings once at its time, and its buttons end it or put it off`() {
        var now = java.time.LocalDateTime.of(2026, 12, 25, 14, 0)
        val reminders = Reminders(app) { now }
        fun of(id: String) = app.store.note(id)!!.reminder
        fun shown() = notifications.allNotifications.map { it.extras.getString("android.title") to it.extras.getString("android.text") }
        rule.runOnUiThread {
            app.store.lock("me", true)
            app.store.save(Note("secret", "كلمة السر", "<p>1234</p>", "1234", "me"))
            app.store.save(app.store.note("ask")!!.remind(Reminder(now.plusHours(2))))
            app.store.save(app.store.note("show")!!.remind(Reminder(now.plusHours(3), Repeat.DAILY)))
            app.store.save(app.store.note("secret")!!.remind(Reminder(now.plusHours(3))))
            app.store.save(app.store.note("gone")!!.remind(Reminder(now.plusHours(1))))
            reminders.plan()
            val zone = java.time.ZoneId.systemDefault()
            fun next() = Instant.ofEpochMilli(alarms.peekNextScheduledAlarm()!!.triggerAtMs).atZone(zone).toLocalDateTime()
            assertEquals(now.plusHours(2), next())
            assertEquals(0, shown().size)
            now = now.plusHours(2); reminders.plan()
            assertEquals(listOf("أسئلة لاجتماع الأحد" to "متى نبدأ التجربة؟ ومن يراجع النتائج؟"), shown())
            // It is not said again, and the others are rung though the phone was off at their time.
            now = now.plusHours(5); reminders.plan()
            assertEquals(3, shown().size)
            assertTrue(shown().toString(), "تذكير من ملاحظة مقفلة" to "اضغط لفتحها بالبصمة" in shown())
            assertTrue(shown().none { "السر" in it.first!! || "1234" in it.second!! })
            assertEquals(java.time.LocalDateTime.of(2026, 12, 26, 17, 0), next())
            reminders.done("ask"); reminders.later("secret"); reminders.done("show")
            assertEquals(0, shown().size)
            assertNull(of("ask"))
            assertEquals(java.time.LocalDateTime.of(2026, 12, 26, 17, 0), of("show")!!.at)
            assertEquals(now.plusHours(1), next())
            // Taken away in the app, it goes from the notifications too.
            now = now.plusHours(1); reminders.plan()
            assertEquals(1, shown().size)
            app.store.save(app.store.note("secret")!!.remind(null)); reminders.plan()
            assertEquals(0, shown().size)
        }
    }

    @Test fun `a note is given a reminder, which the page of reminders ends`() {
        val day = java.time.LocalDate.now()
        rule.runOnUiThread {
            app.store.save(app.store.note("tasks")!!.remind(Reminder(day.minusDays(1).atTime(16, 0))), touch = false)
            app.store.save(app.store.note("en")!!.remind(Reminder(day.plusDays(9).atTime(9, 0), Repeat.WEEKLY)), touch = false)
        }
        start(); openMeetings(); shot("remind-list")
        row("أسئلة لاجتماع الأحد").performClick(); rule.waitForIdle()
        rule.onNodeWithText("تذكير").performClick(); shot("remind-sheet")
        rule.onNodeWithText("تاريخ ووقت آخر").performClick(); shot("remind-day")
        rule.onNodeWithText("الوقت").performClick(); shot("remind-time")
        rule.onNodeWithText("اختيار").performClick(); rule.waitForIdle()
        rule.onNodeWithText("التكرار").performClick(); shot("remind-repeat")
        rule.onNodeWithText("كل يوم").performClick(); rule.waitForIdle()
        rule.onNodeWithText("حفظ").performClick(); rule.waitForIdle()
        assertEquals(Reminder(day.plusDays(1).atTime(9, 0), Repeat.DAILY), app.store.note("ask")!!.reminder)
        shot("remind-set")
        repeat(2) { rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }; shot("remind-home")
        row("التذكيرات").performClick(); shot("remind-page")
        rule.onAllNodesWithContentDescription("إنهاء التذكير").onFirst().performClick(); shot("remind-done")
        assertNull(app.store.note("tasks")!!.reminder)
        rule.onNodeWithText("تراجع").performClick(); rule.waitForIdle()
        assertEquals(day.minusDays(1).atTime(16, 0), app.store.note("tasks")!!.reminder!!.at)
        row("مهام قبل الإطلاق").performClick(); rule.waitForIdle()
        rule.onNodeWithText("أمس 4:00 م").performClick(); shot("remind-missed")
        rule.onNodeWithText("حذف التذكير").performClick(); rule.waitForIdle()
        assertNull(app.store.note("tasks")!!.reminder)
        tool("إرفاق").performClick(); shot("attach-grid")
    }

    private fun cells(v: View = activity.window.decorView): io.github.mabdulwahed.notati.editor.CellEditor? = v as? io.github.mabdulwahed.notati.editor.CellEditor ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { cells(g.getChildAt(it)) } }
    private fun touch(v: View, vararg points: Pair<Float, Float>) = rule.runOnUiThread {
        val now = android.os.SystemClock.uptimeMillis()
        points.forEachIndexed { i, (x, y) -> v.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now + 10 * i, if (i == 0) 0 else 2, x, y, 0)) }
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(now, now + 10 * points.size, 1, points.last().first, points.last().second, 0))
    }

    @Test @Config(qualifiers = "ar-w384dp-h820dp-night-xhdpi")
    fun `a table is put in a note, written in, and changed`() {
        start(); openMeetings()
        row("أفكار العرض الربعي").performClick(); rule.waitForIdle()
        rule.runOnUiThread { editor()!!.requestFocus(); editor()!!.setSelection(editor()!!.doc.text.length) }
        button("إرفاق").performClick(); rule.waitForIdle(); shot("attach-dark")
        tool("التنسيق").performClick(); rule.waitForIdle(); shot("format-table")
        button("جدول").assertHeightIsAtLeast(48.dp).performClick(); rule.waitForIdle()
        val cells = cells()!!
        val body = editor()!!
        fun rows() = body.doc.write().html.let(::parseHtml).lines.firstNotNullOf { it.table }.rows
        fun type(text: String) { rule.runOnUiThread { for (c in text) cells.field.append("$c") }; rule.waitForIdle() }
        fun next() { button("الخلية التالية").performClick(); rule.waitForIdle() }
        type("المورد"); next(); type("السعر"); next(); type("التسليم"); next()
        type("الأول"); next(); type("12,500"); next(); type("6 أسابيع"); next(); type("الثاني"); next(); type("11,8")
        shot("table-typing")
        assertEquals(listOf(listOf("المورد", "السعر", "التسليم"), listOf("الأول", "12,500", "6 أسابيع"), listOf("الثاني", "11,8", "")), rows())
        // The key of the keyboard goes on to a new row after the last cell.
        next(); rule.runOnUiThread { cells.field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT) }; rule.waitForIdle()
        assertEquals(4, rows().size)
        assertEquals(3 to 0, cells.cell!!.let { it.row to it.column })
        button("جدول").performClick(); shot("table-sheet")
        rule.onNodeWithText("حذف هذا الصف").performClick(); rule.waitForIdle()
        assertEquals(3, rows().size)
        rule.onNodeWithText("عمود").performClick(); rule.waitForIdle()
        type("ملاحظات أطول من عرض العمود المعتاد"); shot("table-wide")
        // The field is exactly over its cell.
        rule.runOnUiThread { val (box, _) = body.placeOf(cells.cell!!)!!; assertEquals(box.left.toInt(), cells.field.left); assertEquals(box.top.toInt(), cells.field.top); assertEquals(box.height().toInt(), cells.field.height) }
        rule.runOnUiThread { body.undo() }; rule.waitForIdle()
        assertEquals("", rows()[cells.cell!!.row][cells.cell!!.column])
        rule.runOnUiThread { body.redo() }; rule.waitForIdle()
        button("إنهاء الكتابة في الجدول").performClick(); rule.waitForIdle()
        assertNull(cells.cell)
        shot("table-closed")
        // A finger moves the wide table, and a tap writes in the cell under it.
        val id = body.doc.lines.firstNotNullOf { it.table }.id
        fun place(r: Int, c: Int) = body.placeOf(io.github.mabdulwahed.notati.editor.Cell(id, r, c))!!.first
        val (y, before) = place(1, 0).centerY() to place(1, 0).left
        touch(body, 300f to y, 350f to y, 420f to y, 420f to y); rule.waitForIdle()
        assertTrue("$before ${place(1, 0).left}", place(1, 0).left != before)
        assertNull(cells.cell)
        val at = place(2, 1)
        touch(body, at.centerX() to at.centerY()); rule.waitForIdle()
        assertEquals(2 to 1, cells.cell!!.let { it.row to it.column })
        shot("table-moved")
        button("جدول").performClick(); rule.waitForIdle()
        rule.onNodeWithText("الصف الأول عنوان").performClick(); rule.waitForIdle()
        assertTrue("<th" !in body.doc.write().html)
        rule.onNodeWithText("حذف الجدول").performClick(); rule.waitForIdle()
        assertEquals(0, body.doc.lines.count { it.table != null })
        rule.runOnUiThread { body.undo() }; rule.waitForIdle()
        // It is found by its words, and shown on the card.
        rule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }; shot("table-card")
        assertTrue(app.store.note("show")!!.text, "12,500" in app.store.note("show")!!.text)
        val pages = NotePages(app, false, "جدول", parseHtml(app.store.note("show")!!.body), emptyList(), true) { null }
        val picture = Bitmap.createBitmap(NotePages.WIDTH * 2, NotePages.HEIGHT * 2, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        pages.draw(Canvas(picture).apply { scale(2f, 2f) }, 0)
        File("build/screens/table-pdf.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
