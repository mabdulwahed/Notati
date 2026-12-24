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

/**
 * The letters of a page. A PDF says where each letter is drawn, not in which order they are read, and Android gives some Arabic words back
 * from their last letter to their first. So a word is looked for both ways.
 */
class PdfPage(val text: String) {
    private val plain = normalize(text)
    private val back = normalize(text.reversed())
    fun has(word: String) = word in plain || turns(word) && word in back
}

/** Short words are too often another one when they are read backwards. */
private fun turns(word: String) = word.length > 2 && word.any(::isArabic)
private fun isArabic(c: Char) = Character.UnicodeBlock.of(c).let { it == Character.UnicodeBlock.ARABIC || it == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A || it == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B }

private val ARABIC_WORD = Regex("""[\p{InArabic}\p{InArabicPresentationForms-A}\p{InArabicPresentationForms-B}&&[\p{L}\p{M}]]+""")

/** Turns the words around that are surely backwards: those that start with a letter that only ends a word, or end with the article. And those searched for. */
internal fun turned(text: String, words: List<String> = emptyList()) = ARABIC_WORD.replace(text) { m ->
    val (word, other) = normalize(m.value) to normalize(m.value.reversed())
    val wrong = m.value[0] in "ةى" || word.length > 4 && word.endsWith("لا") && !word.startsWith("ال") || words.any { turns(it) && it in other && it !in word }
    if (wrong) m.value.reversed() else m.value
}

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
    val best = pages.indices.maxByOrNull { i -> words.count(pages[i]::has) } ?: return null
    if (words.none(pages[best]::has)) return null
    val text = turned(pages[best].text, words)
    val at = findRanges(text, words).firstOrNull()?.first ?: 0
    // From the start of a word, not from the middle of it.
    val from = if (at <= 40) 0 else text.indexOf(' ', at - 40).let { if (it in 0..<at) it + 1 else at }
    val to = minOf(text.length, at + 120)
    return PdfHit(att, best + 1, (if (from > 0) "…" else "") + text.substring(from, to).trim() + if (to < text.length) "…" else "")
}
