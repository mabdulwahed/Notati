package io.github.mabdulwahed.notati

import android.app.Application

class App : Application() {
    val store by lazy {
        val first = !filesDir.resolve("notes.json").exists()
        Store(filesDir).also { if (first) it.save(Note.new(getString(R.string.sample_title), SAMPLE)) }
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
