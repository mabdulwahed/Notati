package io.github.mabdulwahed.notati.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.mabdulwahed.notati.*
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.sameHtml
import io.github.mabdulwahed.notati.text.write
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

/** Goes through the screens, and leaves pictures of them in build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ar-w400dp-h840dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<App>()
    private lateinit var activity: MainActivity

    private fun start() { ActivityScenario.launch(MainActivity::class.java).onActivity { activity = it }; rule.waitForIdle() }

    private fun shot(name: String) {
        rule.waitForIdle()
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { root.draw(Canvas(bitmap)) }
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun editor(v: View = activity.window.decorView): NoteEditText? = v as? NoteEditText ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { editor(g.getChildAt(it)) } }

    private fun pictured(): Note {
        fun att(id: String, name: String, type: String, mime: String, size: Int) = buildJsonObject { put("id", id); put("name", name); put("type", type); put("mime", mime); put("size", size) }
        val note = Note.new("ملخص اجتماع تطوير التطبيق", """<p>اتفقنا على <strong>اعتماد التصميم الجديد</strong> والبدء بالمحرر لأنه أصعب جزء.</p><h2>الخطوات التالية</h2><ul data-type="taskList"><li data-type="taskItem" data-checked="false"><label><input type="checkbox"><span></span></label><div><p>إرسال صور الشاشات</p></div></li></ul><div data-attachment="p"></div><p>Next review on Sunday.</p>""")
            .with("pinned" to JsonPrimitive(true), "attachments" to JsonArray(listOf(att("p", "p.png", "image", "image/png", 9), att("f", "محضر الاجتماع.pdf", "file", "application/pdf", 245760))))
        val picture = Bitmap.createBitmap(1200, 500, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply { drawColor(Color.rgb(205, 225, 230)); drawCircle(900f, 140f, 60f, Paint().apply { color = Color.WHITE }) }
        app.store.fileOf(note.attachments[0]).apply { parentFile!!.mkdirs(); outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        app.store.save(note)
        return note
    }

    @Test fun `the first note is shown, edited and saved`() {
        val sample = app.store.notes.single()
        assertTrue(sameHtml(SAMPLE, parseHtml(SAMPLE).write().html))
        pictured()
        start()
        shot("list")
        rule.onNodeWithText(app.getString(R.string.sample_title)).performClick()
        shot("sample")
        val body = editor()!!
        rule.runOnUiThread { body.requestFocus(); body.setSelection(3); body.text.insert(3, "XX") }
        rule.onNodeWithContentDescription("التنسيق").performClick()
        shot("format")
        rule.onNodeWithText("عنوان فرعي").performClick()
        rule.onNodeWithContentDescription("إغلاق").performClick()
        rule.onNodeWithContentDescription("إرفاق").performClick()
        shot("attach")
        rule.onNodeWithText("تم").performClick()
        rule.onNodeWithText("الملاحظات").performClick()
        val saved = app.store.notes.first { it.id == sample.id }
        assertTrue(saved.body, saved.body.startsWith("<h2 dir=\"auto\">هذهXX"))
        assertTrue(saved.updatedAt > sample.updatedAt)
    }

    @Test fun `opening a note does not change it, and an empty new note is not kept`() {
        val note = pictured()
        start()
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500); shot("note")
        rule.onNodeWithText("الملاحظات").performClick()
        assertEquals(note.json, app.store.notes.first { it.id == note.id }.json)
        val before = app.store.notes.size
        rule.onNodeWithContentDescription("ملاحظة جديدة").performClick()
        shot("new")
        rule.onNodeWithText("الملاحظات").performClick()
        assertEquals(before, app.store.notes.size)
    }

    @Test fun `a note that is only looked at does not keep the phone busy`() {
        start()
        rule.onNodeWithContentDescription("ملاحظة جديدة").performClick()
        rule.waitForIdle()
        val body = editor()!!
        rule.runOnUiThread { body.requestFocus() }
        rule.waitForIdle()
        var layouts = 0
        rule.runOnUiThread { body.viewTreeObserver.addOnGlobalLayoutListener { layouts++ } }
        repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        assertTrue("$layouts layouts in 3 seconds", layouts < 3)
    }

    @Test @Config(qualifiers = "ar-w400dp-h840dp-night-xhdpi")
    fun `dark`() {
        val note = pictured()
        start(); shot("list-dark")
        rule.onNodeWithText(note.title).performClick()
        rule.waitForIdle(); Thread.sleep(500); shot("note-dark")
    }
}
