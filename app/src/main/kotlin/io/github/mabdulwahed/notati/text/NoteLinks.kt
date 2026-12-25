package io.github.mabdulwahed.notati.text

/** The address of a note, which a link to it has in place of one on the web. */
const val NOTE_LINK = "notati://note/"

fun noteHref(id: String) = NOTE_LINK + id
fun noteIdOf(href: String?) = href?.takeIf { it.startsWith(NOTE_LINK) }?.removePrefix(NOTE_LINK)?.ifEmpty { null }
val Mark.noteId get() = if (style == Style.LINK) noteIdOf(href) else null

/** Gives each link to a note the name that the note has now. `name` returns null for one that keeps what it has. */
fun Doc.nameLinks(name: (String) -> String?): Doc {
    var out = this
    for (link in noteLinks.sortedByDescending { it.start }) {
        val old = text.substring(link.start, link.end)
        val new = name(link.noteId!!)?.replace(Regex("[\\s$ATOM]+"), " ")?.trim()?.ifEmpty { null } ?: continue
        if (new == old || '\n' in old) continue
        val by = new.length - old.length
        // What starts or ends in the old name takes in the new one whole.
        fun start(p: Int) = if (p >= link.end) p + by else minOf(p, link.start)
        fun end(p: Int) = if (p <= link.start) p else maxOf(p, link.end) + by
        out = Doc(out.text.replaceRange(link.start, link.end, new), out.lines, joinMarks(out.marks.map { it.copy(start = start(it.start), end = end(it.end)) }), out.tail)
    }
    return out
}

/** Puts a link to a note after the selection, set off from the words beside it. */
fun Doc.insertNoteLink(id: String, name: String, at: Int): Edited {
    val before = text.getOrNull(at - 1)?.let { !it.isWhitespace() && it != ATOM && it !in "([«\"" } == true
    val after = text.getOrNull(at)?.isWhitespace() != true || text[at] == '\n'
    val word = name.replace(Regex("[\\s$ATOM]+"), " ").trim()
    val made = replace(at, at, (if (before) " " else "") + word + if (after) " " else "", emptySet())
    // After a picture the words go to a line of their own.
    val start = made.doc.text.lastIndexOf(word, made.start - word.length)
    return Edited(made.doc.setStyle(Style.LINK, start, start + word.length, true, noteHref(id)), made.start)
}

/** Leads a link to another note, whose name it takes. */
fun Doc.relink(link: Mark, id: String, name: String): Doc =
    setStyle(Style.LINK, link.start, link.end, true, noteHref(id)).nameLinks { if (it == id) name else null }

/** The words around the first link to a note, and where in them its name is. Null when the name stands alone. */
fun Doc.aroundLink(id: String): Pair<String, IntRange>? {
    val link = noteLinks.firstOrNull { it.noteId == id } ?: return null
    val i = lineAt(link.start)
    val (from, to) = startOf(i) to minOf(endOf(i), link.end + 80)
    val near = text.lastIndexOf(' ', maxOf(from, link.start - 24)).let { if (link.start - from < 32 || it < from) from else it + 1 }
    val words = text.substring(near, to).trimEnd()
    if (words.trim() == text.substring(link.start, link.end).trim()) return null
    val lead = if (near > from) "… " else ""
    val at = link.start - near + lead.length
    return lead + words to (at..<at + link.end - link.start)
}
