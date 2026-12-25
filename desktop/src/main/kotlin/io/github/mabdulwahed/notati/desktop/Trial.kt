package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.mabdulwahed.notati.text.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** The one note of the editor's trial, in a folder of its own. It is no part of the notes that sync. */
class Trial(val folder: File) {
    private val body = File(folder, "note.html")
    private val name = File(folder, "title.txt")
    private val pictures = File(folder, "pictures")
    private val shown = HashMap<String, ImageBitmap?>()

    fun read(): Pair<String, Doc>? = if (!body.exists()) null else runCatching { (if (name.exists()) name.readText() else "") to parseHtml(body.readText()) }.getOrNull()

    fun write(title: String, doc: Doc) {
        folder.mkdirs()
        save(name, title.toByteArray()); save(body, doc.write().html.toByteArray())
    }

    /** Whole or not at all, also if the computer stops in between. */
    private fun save(file: File, bytes: ByteArray) {
        val part = File(file.path + ".part")
        part.writeBytes(bytes)
        Files.move(part.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    fun addPicture(bytes: ByteArray): String {
        val id = UUID.randomUUID().toString()
        pictures.mkdirs()
        File(pictures, id).writeBytes(bytes)
        return id
    }
    fun has(id: String) = runCatching { UUID.fromString(id) }.isSuccess && File(pictures, id).exists()
    fun pictureOf(id: String): ImageBitmap? = shown.getOrPut(id) { if (!has(id)) null else runCatching { org.jetbrains.skia.Image.makeFromEncoded(File(pictures, id).readBytes()).toComposeImageBitmap() }.getOrNull() }

    companion object {
        /** Not in the program's own folder, %LOCALAPPDATA%\Notati, which is emptied when it is removed. */
        fun folder() = File(System.getProperty("notati.folder") ?: System.getenv("LOCALAPPDATA")?.let { "$it\\Notati Data\\trial" } ?: (System.getProperty("user.home") + "/.notati/trial"))

        const val TITLE = "تجربة المحرر"
        private fun task(done: Boolean, text: String) = "<li data-checked=\"$done\" data-type=\"taskItem\"><div><p>$text</p></div></li>"
        fun sample() = parseHtml(
            "<p>هذه ملاحظة للتجربة فقط. اكتب فيها ما تشاء، واحذف وانسخ والصق. <strong>لا تُزامَن</strong> ولا تظهر على هاتفك.</p>" +
                "<h2>جرّب هذه</h2><ul data-type=\"taskList\">" +
                task(true, "فتح التطبيق") +
                task(false, "الكتابة بالعربية، ومعها English وأرقام مثل 2026 و9:42 في السطر نفسه") +
                task(false, "تحريك المؤشر بالأسهم، والتحديد بالفأرة وبزر Shift") +
                task(false, "نسخ فقرة من Word أو من المتصفح ولصقها هنا") +
                task(false, "لصق صورة، أو إضافتها من زر الصورة") +
                "</ul><h2>أمثلة على التنسيق</h2><p>نص <strong>غامق</strong> و<em>مائل</em> و<u>تحته خط</u> و<mark>مظلل</mark>، ورابط إلى <a href=\"https://github.com/mabdulwahed/notati\">صفحة نوتاتي</a> يُفتح بالضغط مع Ctrl.</p>" +
                "<ol><li><p>أول</p><ul><li><p>فرع داخله، بزر Tab</p></li></ul></li><li><p>ثانٍ</p></li></ol><blockquote><p>اقتباس في سطر</p></blockquote>" +
                "<details open=\"\"><summary>قسم يُطوى</summary><div data-type=\"detailsContent\"><p>اضغط السهم لإخفاء هذا السطر.</p></div></details>" +
                "<p>This line is in English, so it starts from the left.</p><p></p>",
        )
    }
}
