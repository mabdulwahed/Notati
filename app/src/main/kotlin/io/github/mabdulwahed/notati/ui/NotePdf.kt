package io.github.mabdulwahed.notati.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.Doc
import io.github.mabdulwahed.notati.text.Kind
import io.github.mabdulwahed.notati.text.setSectionOpen
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A note laid out on A4 pages: black on white whatever the colours of the app, every section open, web addresses whole, and the names of its files at the end.
 * It is laid out larger than it is drawn, since Android places letters on whole pixels.
 */
class NotePages(base: Context, paired: Boolean, title: String, doc: Doc, files: List<String>, rtl: Boolean, pictureOf: (String) -> Bitmap?) {
    // The page is laid out alike on every phone.
    private val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { densityDpi = (DENSITY * 160).toInt(); fontScale = 1f })
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR }
    private val height = ((HEIGHT - 2 * MARGIN) * SCALE).toInt()

    /** From where to where in the column each page goes. */
    val pages: List<IntRange>

    init {
        val colors = Light.editor
        fun text(what: String, size: Float, weight: Int, color: Int, above: Int) = TextView(context).apply {
            text = what
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color)
            typeface = if (paired) pairedTypeface(context, weight) else Typeface.create(typeface, weight, false)
            textDirection = if (rtl) View.TEXT_DIRECTION_FIRST_STRONG_RTL else View.TEXT_DIRECTION_FIRST_STRONG_LTR
            setPadding(0, (above * DENSITY).toInt(), 0, (10 * DENSITY).toInt())
        }
        val body = NoteEditText(context, colors, TextLook(paired)).apply { plain = true; startRtl = rtl; this.pictureOf = pictureOf }
        if (title.isNotBlank()) column.addView(text(title, 24f, 700, colors.text, 0))
        column.addView(body, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lay() // pictures are as wide as the page, so that has to be known first
        body.load(doc.lines.indices.fold(doc) { d, i -> if (d.lines[i].kind == Kind.SUMMARY) d.setSectionOpen(i, true) else d })
        if (files.isNotEmpty()) {
            column.addView(text(context.getString(R.string.files), 15f, 700, colors.faint, 18))
            for (name in files) column.addView(text(name, 15f, 400, colors.text, 0))
        }
        lay()
        // A page ends between two rows of letters.
        val ends = (0 until column.childCount).map(column::getChildAt).flatMap { v ->
            v as TextView
            if (v is NoteEditText) v.rowEnds.map { v.top + it } else (0 until v.lineCount).map { v.top + v.totalPaddingTop + v.layout.getLineBottom(it) }
        }
        pages = pagesOf(ends, height)
    }

    private fun lay() {
        val width = ((WIDTH - 2 * MARGIN) * SCALE).toInt()
        column.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        column.layout(0, 0, width, column.measuredHeight)
    }

    /** Draws a page on a canvas of `WIDTH` by `HEIGHT`. */
    fun draw(canvas: Canvas, page: Int) {
        val part = pages[page]
        canvas.save()
        canvas.translate(MARGIN.toFloat(), MARGIN.toFloat())
        canvas.scale(1 / SCALE, 1 / SCALE)
        canvas.clipRect(0, 0, column.width, part.last - part.first)
        canvas.translate(0f, -part.first.toFloat())
        column.draw(canvas)
        canvas.restore()
        if (pages.size > 1) canvas.drawText("${page + 1} / ${pages.size}", WIDTH / 2f, HEIGHT - MARGIN / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Light.editor.faint; textAlign = Paint.Align.CENTER })
    }

    fun write(file: File) {
        val pdf = PdfDocument()
        try {
            for (i in pages.indices) pdf.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, i + 1).create()).let { draw(it.canvas, i); pdf.finishPage(it) }
            file.outputStream().use(pdf::writeTo)
        } finally { pdf.close() }
    }

    companion object {
        const val WIDTH = 595
        const val HEIGHT = 842
        const val MARGIN = 48
        private const val SCALE = 4f
        private const val DENSITY = .72f * SCALE // letters of 17 on the phone are of 12 points on paper
    }
}

/** Puts rows that end at `ends` on pages of this height. A row that is higher than a page goes on over the next. */
fun pagesOf(ends: List<Int>, height: Int): List<IntRange> {
    val pages = ArrayList<IntRange>()
    var from = 0
    var last = 0
    for (end in ends) {
        if (end - from > height && last > from) { pages += from..last; from = last }
        while (end - from > height) { pages += from..from + height; from += height }
        last = end
    }
    if (last > from || pages.isEmpty()) pages += from..last
    return pages
}

/** What a note is called as a file. */
fun fileNameOf(title: String, otherwise: String) = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ").trim().trimStart('.').take(80).trim().ifEmpty { otherwise } + ".pdf"

/** Sends the note to another app as a PDF. Pictures that are only in OneDrive are brought first. */
suspend fun Context.sharePdf(app: AppState, title: String, doc: Doc, attachments: List<Attachment>) {
    val placed = doc.lines.mapNotNull { it.attachment }.toSet()
    val pictures = attachments.filter { it.id in placed && it.isPicture }
    bringPictures(app.store, pictures)
    val width = if (pictures.size > 8) 700 else 1100
    val bitmaps = withContext(Dispatchers.IO) { pictures.associate { it.id to readPicture(app.store.shownFile(it), width) } }
    val rtl = (title + doc.text).firstNotNullOfOrNull { io.github.mabdulwahed.notati.editor.isRtl(it) } ?: resources.getBoolean(R.bool.rtl)
    val pages = NotePages(this, app.prefs.text.paired, title, doc, attachments.filter { it.id !in placed }.map { it.name }, rtl, bitmaps::get)
    val file = File(cacheDir, "share").run { deleteRecursively(); mkdirs(); resolve(fileNameOf(title, getString(R.string.note_file))) }
    try { withContext(Dispatchers.IO) { pages.write(file) } } catch (e: java.io.IOException) { return toast(R.string.pdf_failed) }
    val uri = uriFor(file)
    val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_SUBJECT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(file.name, uri)
    start(Intent.createChooser(send, null))
}

private suspend fun Context.bringPictures(store: Store, pictures: List<Attachment>) {
    val sync = (applicationContext as App).sync
    val away = pictures.filter { !store.fileOf(it).exists() && sync.has(it) }
    if (away.isEmpty()) return
    toast(R.string.file_coming)
    withTimeoutOrNull(20_000) { for (att in away) suspendCancellableCoroutine { go -> sync.bring(att) { if (go.isActive) go.resume(Unit) } } }
}
