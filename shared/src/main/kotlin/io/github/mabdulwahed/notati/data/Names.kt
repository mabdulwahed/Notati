package io.github.mabdulwahed.notati.data

import io.github.mabdulwahed.notati.text.*

/** What notes are called where others speak of them. `hidden` are the folders that are locked now, whose notes keep their names to themselves. */
class Names(private val untitled: String, private val locked: String) {
    /** The title of a note, or its first words. */
    fun of(note: Note) = note.title.ifBlank {
        // The words can hold the name of a locked note.
        if (NOTE_LINK in note.body) "" else note.text.replace(ATOM, ' ').replace("\t", " · ").lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
    }.trim().take(120).ifEmpty { note.attachments.firstOrNull()?.name ?: untitled }

    /** The name that a link to a note shows. Null for a note that is not here. */
    fun ofLinked(store: Store, id: String, hidden: Set<String>): String? {
        val note = store.note(id) ?: return null
        return if (note.folderId in hidden) locked else of(note)
    }

    /** The note with the names that the notes it links to have now, for a place that only shows it. */
    fun named(store: Store, note: Note, hidden: Set<String>): Note {
        if (NOTE_LINK !in note.body) return note
        val doc = parseHtml(note.body)
        val now = doc.nameLinks { ofLinked(store, it, hidden) }
        return if (now == doc) note else now.write().let { note.copy(body = it.html, text = it.text) }
    }
}

/** A note that links to another, with the words around the link and where its name is in them. */
class Mention(val note: Note, val around: Pair<String, IntRange>?)

/** Those of `notes` that link to this one, the last edited first. `named` gives them the names of now. */
fun mentionsOf(id: String, notes: List<Note>, named: (Note) -> Note): List<Mention> = notes.filter { !it.trashed && it.id != id && "${noteHref(id)}\"" in it.body }.sortedByDescending { it.updatedAt }
    .map { Mention(it, parseHtml(named(it).body).aroundLink(id)) }

private const val MOST = 50

/** The notes to link to, each with its name as `normalize` makes it: those edited last, or those with the words that are searched for, first in their names. */
fun linkable(names: List<Pair<Note, String>>, words: List<String>, named: (Note) -> Note): List<Note> {
    if (words.isEmpty()) return names.take(MOST).map { it.first }
    val (first, others) = names.partition { (_, name) -> words.all { it in name } }
    return (first + others.filter { (note, name) -> normalize(named(note).text).let { text -> words.all { it in text || it in name } } }).take(MOST).map { it.first }
}

/** What a note is called as a PDF file. */
fun fileNameOf(title: String, otherwise: String) = title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), " ").trim().trimStart('.').take(80).trim().ifEmpty { otherwise } + ".pdf"
