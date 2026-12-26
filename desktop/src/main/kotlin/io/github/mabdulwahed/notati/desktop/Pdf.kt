package io.github.mabdulwahed.notati.desktop

import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.TimeUnit
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Pdf")

/** The side that each part starts from, as the app has it: that of its first letters, or of the page. A browser would not look into the parts of a list for it. */
private fun sided(html: String, rtl: Boolean) = Regex("""<(\w+) dir="auto"""").replace(html) { m ->
    val tag = m.groupValues[1]
    if (tag == "table" || tag == "tr") return@replace "<$tag"
    val inside = html.substring(m.range.last + 1, html.indexOf("</$tag>", m.range.last).let { if (it < 0) html.length else it }).substringAfter('>')
    var skip = false
    val own = inside.firstNotNullOfOrNull { c -> if (c == '<') skip = true; if (c == '>') skip = false; if (skip) null else isRtl(c) }
    "<$tag dir=\"${if (own ?: rtl) "rtl" else "ltr"}\""
}

/**
 * A note as a page to be printed, as in the Android app: black on white whatever the colours of the app, every section open, web addresses whole, and the
 * names of its files at the end. `pictures` has the names that the files of pictures have beside the page.
 */
fun pageOf(title: String, body: String, files: List<String>, filesTitle: String, pictures: Map<String, String>, look: TextLook, rtl: Boolean, numbered: Boolean): String {
    val words = body.replace(Regex("""<div dir="auto" data-attachment="([^"]*)"></div>""")) { m -> pictures[unescapeHtml(m.groupValues[1])]?.let { "<img src=\"$it\">" }.orEmpty() }
        .replace(Regex("<details(?![^>]* open)"), "<details open=\"\"")
        // On paper a note can't be opened.
        .replace(Regex("""<a\b[^>]*href="$NOTE_LINK[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL), "<span class=\"note\">$1</span>")
        .let { sided(it, rtl) }
    val font = if (look.paired) "Inter, Plex, 'Segoe UI', sans-serif" else "'Segoe UI', sans-serif"
    val faces = if (!look.paired) "" else "@font-face { font-family: Inter; src: url(inter.ttf); font-weight: 100 900; unicode-range: U+0-5FF, U+1E00-22FF; }" +
        listOf(400 to "regular", 500 to "medium", 600 to "semibold", 700 to "bold").joinToString("") { (weight, name) -> "@font-face { font-family: Plex; src: url(plex_arabic_$name.ttf); font-weight: $weight; }" }
    val numbers = if (numbered) "@bottom-center { content: '\\2066' counter(page) ' / ' counter(pages) '\\2069'; font: 9pt $font; color: #6a6a70; }" else ""
    return """<!DOCTYPE html><html dir="${if (rtl) "rtl" else "ltr"}"><head><meta charset="utf-8"><title>${escapeHtml(title)}</title><style>
$faces
@page { size: A4; margin: 48pt; $numbers }
* { box-sizing: border-box; }
body { margin: 0; font: 12pt/1.6 $font; color: #1c1c1e; overflow-wrap: anywhere; -webkit-print-color-adjust: exact; }
h1.title { font-size: 18pt; line-height: 1.4; margin: 0 0 8pt; }
h1, h2, h3, h4, h5, h6 { font-size: 13.5pt; line-height: 1.5; margin: 10pt 0 3pt; break-after: avoid; }
.words h1 { font-size: 16pt; }
p { margin: 0 0 5pt; min-height: 1.6em; white-space: pre-wrap; orphans: 2; widows: 2; }
ul, ol { margin: 0 0 5pt; padding-inline-start: 18pt; } li p { margin: 0 0 2pt; }
ul[data-type=taskList] { list-style: none; padding: 0; }
li[data-type=taskItem] { display: flex; gap: 7pt; } li[data-type=taskItem] > div { flex: 1; min-width: 0; }
li[data-type=taskItem] input { display: none; }
li[data-type=taskItem] label span { display: block; width: 11pt; height: 11pt; margin-top: 4pt; border: 1pt solid #6a6a70; border-radius: 50%; }
li[data-checked=true] > label span { background: #dc9f00; border-color: #dc9f00; }
li[data-checked=true] > div > p { color: #6a6a70; text-decoration: line-through; }
blockquote { margin: 0 0 6pt; padding-inline-start: 10pt; border-inline-start: 2.5pt solid #dc9f00; }
pre { margin: 0 0 6pt; padding: 8pt 10pt; background: #f2f2f4; border-radius: 6pt; white-space: pre-wrap; } code { font-family: Consolas, 'Cascadia Mono', monospace; font-size: 10.5pt; }
p code { background: #f2f2f4; padding: 0 3pt; border-radius: 3pt; } mark { background: #ffe9a3; color: inherit; } a, .note { color: #885d00; } a { text-decoration: underline; }
details { margin: 0 0 6pt; } summary { list-style: none; font-weight: 600; margin: 6pt 0 3pt; } summary::-webkit-details-marker { display: none; } [data-type=detailsContent] { padding-inline-start: 12pt; }
hr { border: 0; border-top: 1pt solid #d5d5da; margin: 10pt 0; }
img { display: block; max-width: 100%; max-height: 240mm; margin: 4pt 0 8pt; border-radius: 6pt; break-inside: avoid; }
table { width: 100%; border-collapse: collapse; margin: 4pt 0 8pt; } th, td { border: 1pt solid #c9c9cf; padding: 5pt 8pt; vertical-align: top; text-align: start; } th { background: #f2f2f4; font-weight: 600; } td p, th p { margin: 0; } tr { break-inside: avoid; }
.files { margin-top: 14pt; } .files h4 { font-size: 11pt; color: #6a6a70; margin: 0 0 4pt; } .files p { font-size: 11pt; margin: 0 0 3pt; }
</style></head><body>${if (title.isBlank()) "" else sided("<h1 dir=\"auto\" class=\"title\">${escapeHtml(title)}</h1>", rtl)}<div class="words">$words</div>${
        if (files.isEmpty()) "" else "<div class=\"files\"><h4>${escapeHtml(filesTitle)}</h4>${files.joinToString("") { sided("<p dir=\"auto\">${escapeHtml(it)}</p>", rtl) }}</div>"
    }</body></html>"""
}

/** Every Windows has Edge, and what prints a page there can make a PDF of it. */
fun printer(): File? {
    System.getProperty("notati.printer")?.let { return File(it) }
    val roots = listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull(System::getenv)
    return listOf("Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe").flatMap { path -> roots.map { File(it, path) } }.firstOrNull { it.exists() }
}

/** Makes `to` of a page in `folder`. The browser gets a folder of its own there, so that it does not go to the person's open one. Not for the main thread. */
fun print(printer: File, folder: File, html: String, to: File) {
    val page = File(folder, "note.html").apply { writeText(html) }
    val said = File(folder, "said.txt")
    to.delete()
    val run = ProcessBuilder(listOf(printer.path, "--headless", "--disable-gpu", "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync", "--user-data-dir=${File(folder, "browser").path}", "--no-pdf-header-footer", "--print-to-pdf=${to.path}") +
        (if (onWindows) emptyList() else listOf("--no-sandbox")) + page.toURI().toASCIIString()).redirectErrorStream(true).redirectOutput(said).start()
    if (!run.waitFor(90, TimeUnit.SECONDS)) { run.descendants().forEach { it.destroyForcibly() }; run.destroyForcibly(); throw IOException("the browser did not end") }
    if (to.length() == 0L) throw IOException("the browser made nothing: ${said.readText().takeLast(500)}")
}

fun pagesIn(pdf: File) = Regex("/Type\\s*/Page\\b").findAll(pdf.readText(Charsets.ISO_8859_1)).count()

/** Not for the main thread. */
fun makePdf(printer: File, title: String, body: String, files: List<String>, filesTitle: String, pictures: Map<String, File>, look: TextLook, rtl: Boolean, to: File) {
    val folder = Files.createTempDirectory("notati-pdf").toFile()
    try {
        if (look.paired) for (name in listOf("inter", "plex_arabic_regular", "plex_arabic_medium", "plex_arabic_semibold", "plex_arabic_bold")) File(folder, "$name.ttf").writeBytes(TextLook::class.java.getResourceAsStream("/font/$name.ttf")!!.use { it.readBytes() })
        val names = pictures.entries.withIndex().associate { (i, one) -> one.key to "picture$i".also { one.value.copyTo(File(folder, it)) } }
        val made = File(folder, "note.pdf")
        fun make(numbered: Boolean) = print(printer, folder, pageOf(title, body, files, filesTitle, names, look, rtl, numbered), made)
        make(true)
        if (pagesIn(made) == 1) make(false) // a single page has no number
        Files.copy(made.toPath(), to.toPath(), REPLACE_EXISTING)
    } finally { repeat(10) { if (folder.deleteRecursively()) return@repeat; Thread.sleep(100) } }
}

/** Saves a note as a PDF where the person wants it. Pictures that are only in OneDrive are brought first. */
fun Desk.savePdf(of: Note) {
    saveOpen()
    val note = store.note(of.id) ?: return
    val with = printer() ?: return say(words.say("pdf_no_browser"))
    val chosen = picker.saveAs(fileNameOf(note.title, words.say("note_file"))) ?: return
    val to = if (chosen.name.endsWith(".pdf", true)) chosen else File(chosen.path + ".pdf")
    val pictures = note.attachments.filter { it.isPicture }.associateBy { it.id }
    val doc = parseHtml(note.body) { it in pictures }.nameLinks { names.ofLinked(store, it, hidden) }
    val placed = doc.lines.mapNotNull { it.attachment }.toSet()
    val rtl = (note.title + doc.text).firstNotNullOfOrNull(::isRtl) ?: words.rtl
    say(words.say("pdf_making"), "file_text")
    work {
        try {
            val cloud = sync
            if (cloud != null) for (att in pictures.values) if (att.id in placed && !store.fileOf(att).exists() && cloud.has(att)) CompletableDeferred<Unit>().let { come -> cloud.bring(att) { come.complete(Unit) }; withTimeoutOrNull(20_000) { come.await() } }
            withContext(io) {
                makePdf(with, note.title, doc.write().html, note.attachments.filter { it.id !in placed }.map { it.name }, words.say("files"), pictures.filterKeys { it in placed }.mapValues { store.shownFile(it.value) }.filterValues { it.exists() }, prefs.text, rtl, to)
            }
            say(words.say("file_saved", to.name), "file_text", "folder_open" to "open") { runCatching { picker.open(to) } }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { log.log(Level.WARNING, "no PDF", e); say(words.say("pdf_failed")) }
    }
}
