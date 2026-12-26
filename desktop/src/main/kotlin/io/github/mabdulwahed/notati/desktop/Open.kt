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

/** The note that is open. What is written in it goes to the store a moment later, and when it is left. */
class Open(private val desk: Desk, note: Note, private val isNew: Boolean = false) {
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
    private var stored: Doc

    init {
        editing.load(parseHtml(note.body) { files[it]?.isPicture == true })
        editing.readOnly = note.trashed
        stored = editing.doc
        inText += picturesIn(stored)
    }

    private fun picturesIn(doc: Doc) = doc.lines.mapNotNull { it.attachment }

    fun save() {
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

    fun copy() {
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
        val styled = if (plain) null else desk.clip.html()?.let { runCatching { readPasted(it, ::known) }.getOrNull() }?.takeIf { it.text.isNotBlank() }
        when {
            styled != null && (!styled.isPlain || text == null) -> editing.insert(styled)
            !text.isNullOrEmpty() -> editing.type(text)
            !plain -> addPictures(desk.clip.pictures())
        }
    }
}
