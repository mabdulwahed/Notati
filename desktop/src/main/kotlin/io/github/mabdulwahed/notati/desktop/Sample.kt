package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.SAMPLE_ID
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.write

private fun task(done: Boolean, text: String) = "<li data-checked=\"$done\" data-type=\"taskItem\"><div><p>$text</p></div></li>"

/** What the app opens with for the first time. */
val SAMPLE = "<p>هذه ملاحظة للتجربة، <strong>غيّر فيها ما تشاء</strong> أو احذفها.</p><h2>جرّب هذه</h2><ul data-type=\"taskList\">" +
    task(false, "أنشئ ملاحظة بالزر الأصفر، أو بالضغط على Ctrl+N") +
    task(false, "أنشئ مجلداً، ثم انقل إليه هذه الملاحظة") +
    task(false, "اضغط بالزر الأيمن على ملاحظة أو مجلد أو وسم لترى ما يمكن عمله") +
    task(false, "ابحث بالضغط على Ctrl+F") +
    task(true, "افتح نوتاتي على الحاسوب") +
    "</ul><h2>أمثلة على التنسيق</h2><p>نص <strong>غامق</strong> و<em>مائل</em> و<u>تحته خط</u> و<mark>مظلل</mark>، ورابط إلى <a href=\"https://github.com/mabdulwahed/notati\">صفحة نوتاتي</a> يُفتح بالضغط مع Ctrl.</p>" +
    "<ol><li><p>أول</p><ul><li><p>فرع داخله، بزر Tab</p></li></ul></li><li><p>ثانٍ</p></li></ol><blockquote><p>اقتباس في سطر</p></blockquote>" +
    "<details open=\"\"><summary>قسم يُطوى</summary><div data-type=\"detailsContent\"><p>اضغط السهم لإخفاء هذا السطر.</p></div></details>" +
    "<p>This line is in English, so it starts from the left.</p><p></p>"

fun sampleNote(title: String, deviceId: String) = parseHtml(SAMPLE).write().let { (html, text) -> Note(SAMPLE_ID, title = title, body = html, text = text, deviceId = deviceId) }
