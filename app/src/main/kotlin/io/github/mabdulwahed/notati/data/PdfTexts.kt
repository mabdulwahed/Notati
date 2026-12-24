package io.github.mabdulwahed.notati.data

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

class PdfPage(val text: String) { val plain = normalize(text) }

/** Where in a PDF the words were found, with the text around them. `page` counts from 1. */
data class PdfHit(val att: Attachment, val page: Int, val around: String)

/**
 * The letters of the PDFs in the notes, for searching. They are read once and kept beside each file, so they are still found
 * after the file was removed to make room. A file that never was on this phone is not read.
 */
class PdfTexts(private val store: Store, private val scope: CoroutineScope, private val read: (File) -> List<String>) {
    /** By the ids of the attachments. */
    var pages by mutableStateOf<Map<String, List<PdfPage>>>(emptyMap())
        private set
    private var looking: Job? = null

    /** Reads what was not read yet. */
    fun look() {
        if (looking?.isActive == true) return
        looking = scope.launch {
            val tried = HashSet<String>()
            while (true) {
                val next = store.notes.firstNotNullOfOrNull { n -> n.attachments.find { it.mime == PDF && it.id !in pages && tried.add(it.id) } } ?: break
                val found = withContext(Dispatchers.IO) { runCatching { textFor(next) }.onFailure { Log.w("PdfTexts", "not kept", it) }.getOrNull()?.map(::PdfPage) }
                if (found != null) pages = pages + (next.id to found)
            }
        }
    }

    private fun textFor(att: Attachment): List<String>? {
        val file = store.fileOf(att)
        val kept = File(file.parentFile!!, ".text")
        if (kept.exists()) return Json.parseToJsonElement(kept.readText()).jsonArray.map { it.jsonPrimitive.content }
        if (!file.exists()) return null
        // One that is locked with a password, or broken, has no letters to find, and is not tried each time.
        val text = runCatching { read(file) }.getOrDefault(emptyList())
        kept.writeText(JsonArray(text.map(::JsonPrimitive)).toString())
        return text
    }

    companion object { const val PDF = "application/pdf" }
}

private const val MOST_PAGES = 500

/** The letters of each page. */
internal fun textOf(file: File): List<String> = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
    PdfRenderer(fd).use { pdf ->
        (0 until minOf(pdf.pageCount, MOST_PAGES)).map { i -> pdf.openPage(i).use { page -> page.textContents.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim() } }
    }
}

/** The page that has most of the words, or null if none has any. */
fun pdfHit(att: Attachment, pages: List<PdfPage>, words: List<String>): PdfHit? {
    val best = pages.indices.maxByOrNull { i -> words.count { it in pages[i].plain } } ?: return null
    if (words.none { it in pages[best].plain }) return null
    val text = pages[best].text
    val at = findRanges(text, words).firstOrNull()?.first ?: 0
    // From the start of a word, not from the middle of it.
    val from = if (at <= 40) 0 else text.indexOf(' ', at - 40).let { if (it in 0..<at) it + 1 else at }
    val to = minOf(text.length, at + 120)
    return PdfHit(att, best + 1, (if (from > 0) "…" else "") + text.substring(from, to).trim() + if (to < text.length) "…" else "")
}
