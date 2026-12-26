package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.awt.Desktop
import java.io.File
import java.io.IOException
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Files")

/** Windows' own windows for choosing files. Tests put others in their place. */
class Picker(val pictures: () -> List<File> = { emptyList() }, val files: () -> List<File> = { emptyList() }, val saveAs: (name: String) -> File? = { null }, val zip: () -> File? = { null }, val open: (File) -> Unit = { Desktop.getDesktop().open(it) })

private val MIMES = mapOf(
    "pdf" to "application/pdf", "txt" to "text/plain", "csv" to "text/csv", "zip" to "application/zip", "doc" to "application/msword", "xls" to "application/vnd.ms-excel", "ppt" to "application/vnd.ms-powerpoint",
    "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "wav" to "audio/wav", "ogg" to "audio/ogg", "mp4" to "video/mp4", "mov" to "video/quicktime", "mkv" to "video/x-matroska", "webm" to "video/webm", "avi" to "video/x-msvideo",
)
/** A picture that this app can't show is kept as any other file. */
fun mimeOf(name: String) = MIMES[name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"

fun sizeText(words: Tongue, bytes: Long) = if (bytes < 1024 * 1024) words.say("size_kb", "${maxOf(1, bytes / 1024)}") else words.say("size_mb", "%.1f".format(java.util.Locale.ENGLISH, bytes / 1048576.0))

// ---- Files in other programs ----

/**
 * A file is opened as a copy. When another program has saved something else in the copy, that goes into the note as a new file in the
 * place of the old one, so that OneDrive and the phone get it too. The copies are remembered beside them, also after Notati was closed.
 */
class Lent(private val store: Store, private val folder: File = File(store.folder, "lent")) {
    private class Copy(val file: File, val noteId: String, var att: Attachment, var time: Long, var size: Long) { var seen = 0L to 0L; val about get() = File(file.parentFile, "about.json") }
    private val copies: MutableList<Copy> by lazy { folder.listFiles().orEmpty().mapNotNullTo(ArrayList()) { dir -> runCatching {
        val json = Json.parseToJsonElement(File(dir, "about.json").readText()).jsonObject
        Copy(File(dir, json.string("file")!!), json.string("note")!!, Attachment(json.getValue("attachment").jsonObject), json.getValue("time").jsonPrimitive.long, json.getValue("size").jsonPrimitive.long)
    }.getOrNull() } }

    private fun remember(c: Copy) {
        c.time = c.file.lastModified(); c.size = c.file.length()
        writeWhole(c.about, buildJsonObject { put("file", c.file.name); put("note", c.noteId); put("attachment", c.att.json); put("time", c.time); put("size", c.size) }.toString().toByteArray())
    }

    /** Not for the main thread. */
    @Synchronized fun copyOf(noteId: String, att: Attachment): File {
        copies.find { it.noteId == noteId && it.att.id == att.id && it.file.exists() }?.let { return it.file }
        val from = store.fileOf(att)
        val copy = Copy(File(folder, "${newKey()}/${from.name}"), noteId, att, 0, 0)
        from.inputStream().use { store.copy(it, copy.file) }
        // One can't write in a picture, whose place is in the text. It is saved elsewhere by whoever wants to change it.
        if (att.isPicture) copy.file.setReadOnly()
        remember(copy); copies += copy
        return copy.file
    }

    private class Changed(val copy: Any, val new: Attachment)
    /** What was saved since. One that is still being written waits for the next time, unless `now`. */
    @Synchronized private fun changed(now: Boolean): List<Changed> = copies.mapNotNull { c ->
        val is_ = c.file.lastModified() to c.file.length()
        val before = c.seen
        c.seen = is_
        if (!c.file.exists() || is_.second == 0L || is_ == c.time to c.size || !now && is_ != before) return@mapNotNull null
        try {
            val new = c.file.inputStream().use { store.add(c.att.name, c.att.mime, it) }
            if (c.file.lastModified() to c.file.length() == is_) Changed(c, new) else { store.fileOf(new).parentFile.deleteRecursively(); null }
        } catch (e: IOException) { log.log(Level.INFO, "held by another program", e); null }
    }

    /** Puts what was changed in its notes. For the main thread, but for `io`. */
    suspend fun look(desk: Desk, now: Boolean = false) {
        for (one in withContext(desk.io) { changed(now) }) {
            val copy = one.copy as Copy
            val old = copy.att
            desk.saveNote(copy.noteId)
            val note = store.note(copy.noteId)
            if (note == null) { withContext(desk.io) { store.fileOf(one.new).parentFile.deleteRecursively() }; synchronized(this) { copies -= copy }; continue }
            // If the old one is not there any more, both stay.
            val place = note.attachments.any { it.id == old.id }
            store.save(note.copy(attachments = if (place) note.attachments.map { if (it.id == old.id) one.new else it } else note.attachments + one.new))
            if (place) store.deleteFiles(listOf(old))
            copy.att = one.new
            withContext(desk.io) { synchronized(this@Lent) { remember(copy) } }
            desk.say(desk.words.say("file_updated", old.name), "paperclip")
        }
    }

    /** Every few seconds, and first what was changed while Notati was closed. Copies of days ago that nobody changed go away. */
    suspend fun watch(desk: Desk) {
        store.awaitLoaded()
        look(desk, now = true)
        withContext(desk.io) { synchronized(this@Lent) {
            val old = System.currentTimeMillis() - 2L * 24 * 60 * 60 * 1000
            for (c in copies.toList()) if (c.about.lastModified() < old && c.file.lastModified() to c.file.length() == c.time to c.size) { c.file.setWritable(true); if (c.file.delete()) { c.file.parentFile.deleteRecursively(); copies -= c } }
        } }
        while (true) { delay(3_000); look(desk) }
    }
}

// ---- What is done to files ----

private val coming = HashSet<String>()

/** Does `work` with the file, which may have to come from OneDrive first. */
fun Desk.withFile(att: Attachment, work: suspend (File) -> Unit) {
    fun go() = work { try { work(store.fileOf(att)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; log.log(Level.WARNING, "not done with ${att.name}", e); say(words.say("file_failed")) } }
    if (store.fileOf(att).exists()) return go()
    val from = sync?.takeIf { it.has(att) } ?: return say(words.say("file_missing"))
    if (!coming.add(att.id)) return
    say(words.say("file_coming"))
    from.bring(att) { here -> coming -= att.id; if (here) go() else say(words.say("file_not_brought")) }
}

private var last = "" to 0L

/** The second of two clicks opens nothing again. */
fun Desk.openFile(noteId: String, att: Attachment) {
    val now = System.nanoTime()
    if (last.first == att.id && now - last.second < 1_000_000_000) return
    last = att.id to now
    open(noteId, att)
}
private fun Desk.open(noteId: String, att: Attachment) = withFile(att) { file ->
    // A long film is not copied only to be seen.
    val large = (att.type == "video" || att.isSound) && file.length() > 50L * 1024 * 1024
    val copy = if (large) file else withContext(io) { lent.copyOf(noteId, att) }
    try { withContext(io) { picker.open(copy) } } catch (e: IOException) { log.log(Level.WARNING, "no program", e); say(words.say("no_app")) }
}

fun Desk.saveFile(att: Attachment) = withFile(att) { file ->
    val to = picker.saveAs(file.name) ?: return@withFile
    try { withContext(io) { file.inputStream().use { from -> to.outputStream().use { from.copyTo(it) } } }; say(words.say("file_saved", to.name), "save") } catch (e: IOException) { log.log(Level.WARNING, "not saved", e); say(words.say("file_not_saved")) }
}

fun Desk.fileChoices(note: Note, att: Attachment, red: androidx.compose.ui.graphics.Color, more: Choice? = null, remove: () -> Unit) = listOfNotNull(
    Choice("folder_open", words.say("open")) { openFile(note.id, att) },
    Choice("save", words.say("save_as")) { saveFile(att) },
    more,
) + if (note.trashed) emptyList() else listOf(null, Choice("trash_2", words.say("remove_attachment"), tint = red) { confirm(words.say(if (att.isPicture) "remove_picture_confirm" else "remove_file_confirm"), null, words.say("delete"), remove) })

// ---- How they look ----

@Composable
fun FileIcon(att: Attachment) = Box(Modifier.size(38.dp).background(LocalColors.current.soft, RoundedCornerShape(10.dp)), Alignment.Center) {
    Glyph(when { att.isPicture -> "image"; att.type == "video" -> "film"; att.isSound -> "music"; att.mime == "application/pdf" -> "file_text"; else -> "file" }, LocalColors.current.accent)
}

/** A file with its icon, name and size. */
@Composable
fun FileCard(att: Attachment, about: String, modifier: Modifier, onMenu: (androidx.compose.ui.unit.IntOffset) -> Unit, onClick: () -> Unit) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.border(1.dp, c.line, shape).hovered(shape).mouse(att.name, onMenu) { _, _ -> onClick() }.padding(11.dp, 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        FileIcon(att)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Words(att.name, weight = androidx.compose.ui.text.font.FontWeight.Medium, own = true); Words(about, color = c.muted, size = 13) }
    }
}

/** The files of the note, under its words. */
@Composable
fun FilesBelow(desk: Desk, open: Open, note: Note, modifier: Modifier) {
    val c = LocalColors.current
    val files = open.filesOf(note)
    if (files.isEmpty() && open.adding == 0) return
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 40.dp)) {
        val across = if (maxWidth >= 480.dp) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GroupTitle(t("files"), "paperclip")
            for (row in files.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (att in row) FileCard(att, sizeText(LocalTongue.current, att.size), Modifier.weight(1f), { desk.menu = Menu(it, desk.fileChoices(note, att, c.red) { open.remove(att) }) }) { desk.openFile(note.id, att) }
                repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
            }
            if (open.adding > 0) Words(t("file_adding"), color = c.muted, size = 14)
        }
    }
}

/** Files, or a picture of a page, that are dragged here and let go. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun Modifier.dropped(enabled: Boolean, onOver: (Boolean) -> Unit, onDrop: (List<File>, Picture?) -> Unit): Modifier {
    val (over, drop) = rememberUpdatedState(onOver) to rememberUpdatedState(onDrop)
    val target = remember { object : DragAndDropTarget {
        override fun onEntered(event: DragAndDropEvent) = over.value(true)
        override fun onExited(event: DragAndDropEvent) = over.value(false)
        override fun onEnded(event: DragAndDropEvent) = over.value(false)
        override fun onDrop(event: DragAndDropEvent): Boolean {
            over.value(false)
            val (files, picture) = try { event.awtTransferable.let { w -> SystemClip.filesOf(w).let { it to if (it.isEmpty()) SystemClip.pictureOf(w) else null } } } catch (e: Exception) { log.log(Level.WARNING, "not dropped", e); return false }
            if (files.isEmpty() && picture == null) return false
            drop.value(files, picture)
            return true
        }
    } }
    return if (enabled) dragAndDropTarget({ true }, target) else this
}
