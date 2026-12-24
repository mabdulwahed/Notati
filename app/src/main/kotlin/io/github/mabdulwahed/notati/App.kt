package io.github.mabdulwahed.notati

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.room.Room
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.NotesDatabase
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.data.newKey
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.write
import io.github.mabdulwahed.notati.ui.Prefs

class App : Application() {
    private val settings by lazy { getSharedPreferences("app", MODE_PRIVATE) }
    val prefs by lazy { Prefs(settings) }
    val store by lazy {
        val deviceId = settings.getString("deviceId", null) ?: newKey().also { settings.edit { putString("deviceId", it) } }
        val main = Handler(Looper.getMainLooper())
        Store(Room.databaseBuilder(this, NotesDatabase::class.java, "notati.db").build(), filesDir, deviceId) { main.post(it) }
            .also { it.load { listOf(parseHtml(SAMPLE).write().let { (html, text) -> Note(title = getString(R.string.sample_title), body = html, text = text, deviceId = deviceId) }) } }
    }
}

private fun task(done: Boolean, text: String) =
    """<li dir="auto" data-checked="$done" data-type="taskItem"><label><input type="checkbox"${if (done) " checked=\"checked\"" else ""}><span></span></label><div><p dir="auto">$text</p></div></li>"""

internal val SAMPLE = """<p dir="auto">هذه ملاحظة للتجربة، <strong>غيّر فيها ما تشاء</strong>. اضغط <strong>T</strong> في الشريط لبقية أدوات التنسيق.</p>""" +
    """<h2 dir="auto">ما يستحق التجربة</h2><ul dir="auto" data-type="taskList">""" +
    task(false, "اضغط الدائرة لإنهاء المهمة") + task(false, "اضغط زر السطر الجديد في لوحة المفاتيح لمهمة أخرى") + task(true, "مهمة منتهية تنزل إلى الأسفل") + "</ul>" +
    """<ul dir="auto"><li dir="auto"><p dir="auto">نقطة بالعربية</p></li><li dir="auto"><p dir="auto">An English point starts from the left</p></li></ul>""" +
    """<details dir="auto" open=""><summary dir="auto">قسم يُطوى بالضغط على السهم</summary><div dir="auto" data-type="detailsContent"><p dir="auto">نص داخل القسم فيه <mark>تظليل</mark> و<u>تسطير</u>.</p></div></details>""" +
    """<blockquote dir="auto"><p dir="auto">اقتباس قصير</p></blockquote><p dir="auto"></p>"""
