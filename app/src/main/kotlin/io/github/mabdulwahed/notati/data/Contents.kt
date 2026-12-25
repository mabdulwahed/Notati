package io.github.mabdulwahed.notati.data

import io.github.mabdulwahed.notati.text.ATOM
import io.github.mabdulwahed.notati.text.ListKind
import io.github.mabdulwahed.notati.text.Tasks
import io.github.mabdulwahed.notati.text.listKind
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.withoutAddresses
import io.github.mabdulwahed.notati.text.wordsOf

/** `line` is where it is in the note. */
data class Task(val done: Boolean, val text: String, val line: Int)

/**
 * What a list says about a note: a title, the text under it, and its tasks. A note with no title shows its first line in that place.
 * Web addresses are left out, as a card shows them under the text. A search looks for words in them too.
 */
data class Contents(val title: String, val text: String, val tasks: List<Task>)

private const val BEFORE = 24

fun contentsOf(note: Note, words: List<String> = emptyList()): Contents {
    var text = note.text
    var tasks = emptyList<Task>()
    if ("data-type=\"taskItem\"" in note.body) {
        val doc = parseHtml(note.body)
        tasks = doc.lines.indices.filter { doc.startsItem(it) && doc.lines[it].listKind() == ListKind.TASKS }
            .map { Task(doc.lines[it].item!!.checked == true, doc.textOf(it).trim(), it) }.filter { it.text.isNotEmpty() }
        text = doc.lines.indices.filter { i -> doc.lines[i].path.none { it is Tasks } }.joinToString("\n") { doc.wordsOf(it) }
    }
    val lines = text.replace(ATOM, ' ').replace("\t", " · ").lines().map { it.trim() }.map { if (words.isEmpty()) withoutAddresses(it) else it }.filter { it.isNotEmpty() }
    val out = when {
        note.title.isNotBlank() -> Contents(note.title, lines.joinToString(" "), tasks)
        lines.isEmpty() && tasks.isNotEmpty() -> Contents(tasks[0].text, "", tasks.drop(1))
        else -> Contents(lines.firstOrNull() ?: "", lines.drop(1).joinToString(" "), tasks)
    }
    if (words.isEmpty()) return out
    // The tasks that were searched for come first, and a long text starts a little before the first word found in it.
    return out.copy(text = fromWord(out.text, words), tasks = out.tasks.sortedBy { findRanges(it.text, words).isEmpty() })
}

private fun fromWord(text: String, words: List<String>): String {
    val at = findRanges(text, words).firstOrNull()?.first ?: 0
    if (at < 60) return text
    val space = text.lastIndexOf(' ', at - BEFORE)
    return "… " + text.substring(if (space < 0) at - BEFORE else space + 1)
}
