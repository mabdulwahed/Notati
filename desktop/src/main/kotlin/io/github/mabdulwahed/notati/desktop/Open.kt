package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.withContext
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Open")

/** The note that is open. What is written in it goes to the store a moment later, and when it is left. */
class Open(var desk: Desk, note: Note, private val isNew: Boolean = false) {
    private val store = desk.store
    val id = note.id
    var title by mutableStateOf(TextFieldValue(note.title, TextRange(note.title.length)))
    val editing = Editing()
    /** Goes up when a picture was added, so that the page looks for it. */
    var pictures by mutableIntStateOf(0)
        private set

    /** Every file the note had while it was open, as undoing can bring one back. */
    private val files = note.attachments.associateByTo(LinkedHashMap()) { it.id }
    /** The files that were in the text, and leave the note when they are taken out of it. */
    private val inText = HashSet<String>()
    private lateinit var stored: Doc
    /** How often OneDrive's note had taken the place of this one when it was read. */
    private var arrived = 0

    init { read(note) }

    private fun read(note: Note) {
        note.attachments.associateByTo(files) { it.id }
        editing.load(parseHtml(note.body) { files[it]?.isPicture == true })
        editing.readOnly = note.trashed
        stored = editing.doc
        inText += picturesIn(stored)
        arrived = store.arrivals[id] ?: 0
    }

    /** Shows the note as it came from OneDrive, with the cursor where it was in the words. */
    fun follow() {
        val note = store.note(id) ?: return
        if ((store.arrivals[id] ?: 0) == arrived) return
        val (before, a, b) = Triple(editing.doc.text, editing.start, editing.end)
        read(note)
        val after = editing.doc.text
        val same = before.commonPrefixWith(after).length
        fun place(p: Int) = (if (p <= same) p else after.length - (before.length - p)).coerceIn(0, after.length)
        editing.select(place(a), place(b))
        if (title.text != note.title) title = TextFieldValue(note.title, TextRange(minOf(title.selection.start, note.title.length)))
        pictures++
    }

    /** The links to other notes show the names those have now, which is no edit of this one. */
    fun nameLinks() {
        save()
        val was = editing.doc
        val names = desk.names
        editing.nameLinks { names.ofLinked(store, it, desk.hidden) }
        if (editing.doc !== was) stored = editing.doc
    }

    private fun picturesIn(doc: Doc) = doc.lines.mapNotNull { it.attachment }

    fun save() {
        follow() // what is written over must be what is on the page
        val before = desk.current(id) ?: return
        if (editing.readOnly) return
        val doc = editing.doc
        val changed = doc !== stored
        var after = before.copy(title = title.text)
        if (changed) {
            val here = picturesIn(doc).toSet()
            inText += here
            val known = before.attachments.associateBy { it.id }
            files += known
            val gone = known.values.filter { it.id in inText && it.id !in here }
            gone.forEach(store::remember)
            after = after.copy(attachments = before.attachments - gone.toSet() + here.filter { it !in known }.mapNotNull(files::get))
        }
        var edited = after != before
        if (changed) {
            val written = doc.write()
            after = after.copy(body = written.html, text = written.text)
            // Folding a section is kept, but is not an edit of the note.
            edited = edited || unfolded(written.html) != unfolded(before.body)
            stored = doc
        }
        if (after != before) desk.keep(after, edited)
    }
    private fun unfolded(html: String) = html.replace(Regex("(<details[^>]*) open=\"\""), "$1")

    /** Called once, when the note is left. A new one that nothing was put in does not stay. */
    fun close() {
        save()
        val now = store.note(id) ?: return
        if (isNew && now.isEmpty) store.deleteForever(listOf(now))
        if (onlyLink(now) != null) desk.titles.want(id)
        store.deleteFiles(files.values.filter { file -> now.attachments.none { it.id == file.id } })
    }

    fun pictureOf(id: String): ImageBitmap? = desk.pictures.of(id, files[id]?.let(store::shownFile))

    fun addPictures(all: List<Picture>) {
        if (all.isEmpty() || editing.readOnly) return
        val name = desk.words.say("picture_name", desk.words.date(now(), false).replace(":", "."))
        val added = try { all.map { p -> store.add(p.name ?: "$name.${p.mime.substringAfter('/')}", p.mime, p.bytes.inputStream()) } } catch (e: java.io.IOException) { return desk.say(desk.words.say("add_picture_failed")) }
        added.associateByTo(files) { it.id }
        pictures++
        editing.edit { d, a, b -> (if (a < b) d.replace(a, b, "") else Edited(d, a)).let { it.doc.insertPictures(added.map { p -> p.id }, it.start) } }
    }

    /** How many files are being copied into the app. */
    var adding by mutableIntStateOf(0)
        private set

    /** Pictures go where the cursor is, and other files to the end of the note. */
    fun add(all: List<File>) {
        val chosen = all.filter { it.isFile }
        if (chosen.isEmpty() || editing.readOnly) return
        desk.work {
            adding += chosen.size
            val (shown, others) = ArrayList<Picture>() to ArrayList<Attachment>()
            var failed = false
            try { withContext(desk.io) { for (file in chosen) try {
                pictureIn(file)?.let(shown::add) ?: others.add(file.inputStream().use { store.add(file.name, mimeOf(file.name), it) })
            } catch (e: Exception) { log.log(Level.WARNING, "not added", e); failed = true } } } finally { adding -= chosen.size }
            addPictures(shown); save()
            val note = desk.current(id)
            if (note == null || note.trashed) { store.deleteFiles(others); failed = true } else if (others.isNotEmpty()) { others.associateByTo(files) { it.id }; desk.keep(note.copy(attachments = note.attachments + others)) }
            if (failed) desk.say(desk.words.say("add_file_failed"))
        }
    }

    /** The files that are not in the text: all but the pictures. One taken out of it a moment ago leaves the note with the next save. */
    fun filesOf(note: Note): List<Attachment> { val placed = picturesIn(editing.doc).toSet(); return note.attachments.filter { it.id !in placed && it.id !in inText } }

    fun remove(att: Attachment) {
        save()
        val note = desk.current(id) ?: return
        desk.keep(note.copy(attachments = note.attachments.filter { it.id != att.id }))
        store.deleteFiles(listOf(att))
    }

    fun copy() {
        val cells = editing.cells
        if (cells.open != null) { cells.selected.let { if (it.isNotEmpty()) desk.clip.put(it, Doc(it).write().html) }; return }
        if (editing.start == editing.end) return
        val written = editing.doc.piece(editing.start, editing.end).write()
        desk.clip.put(written.text, written.html)
    }

    /** A picture that was copied from a note of this computer. Both notes then share its file. */
    private fun known(id: String): Boolean {
        if (id !in files) store.notes.firstNotNullOfOrNull { n -> n.attachments.find { it.id == id && it.isPicture } }?.let { files[id] = it; pictures++ }
        return id in files
    }

    /** With its styles if it has any. Words without styles come as they were typed, with the spaces that HTML leaves out. */
    fun paste(plain: Boolean) {
        if (editing.readOnly) return
        val text = desk.clip.text()
        if (editing.cells.open != null) { text?.let { editing.cells.put(it.replace("\r", "")) }; return }
        val styled = if (plain) null else desk.clip.html()?.let { runCatching { readPasted(it, ::known) }.getOrNull() }?.takeIf { it.text.isNotBlank() }
        when {
            styled != null && (!styled.isPlain || text == null) -> editing.insert(styled)
            !text.isNullOrEmpty() -> editing.type(text)
            !plain -> desk.clip.files().let { if (it.isEmpty()) addPictures(desk.clip.pictures()) else add(it) }
        }
    }
}
