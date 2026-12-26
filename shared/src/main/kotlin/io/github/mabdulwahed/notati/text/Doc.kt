package io.github.mabdulwahed.notati.text

/** Styles of letters, in the order in which the web editor nests their tags. */
enum class Style { LINK, BOLD, CODE, ITALIC, STRIKE, UNDERLINE, HIGHLIGHT }

data class Mark(val style: Style, val start: Int, val end: Int, val href: String? = null)

/** Something that holds lines. Neighbouring lines that carry a box with the same id are in the same one. */
sealed interface Box { val id: Int }
data class Quote(override val id: Int) : Box
data class Bullets(override val id: Int) : Box
data class Numbers(override val id: Int, val start: Int = 1) : Box
data class Tasks(override val id: Int) : Box
/** `checked` is null outside a list of tasks. */
data class Item(override val id: Int, val checked: Boolean? = null) : Box
data class Section(override val id: Int, val open: Boolean) : Box
data class SectionBody(override val id: Int) : Box

val Box.isList get() = this is Bullets || this is Numbers || this is Tasks

enum class Kind { PARAGRAPH, HEADING, CODE, SUMMARY, RULE, ATTACHMENT, TABLE }

/**
 * What a line of the text is. `path` goes from the outermost box inwards.
 * A `joined` line belongs to the same paragraph as the one before it: a line break in a paragraph, or the next line of a block of code.
 */
data class Line(
    val kind: Kind = Kind.PARAGRAPH,
    val path: List<Box> = emptyList(),
    val level: Int = 0,
    val align: String? = null,
    val language: String? = null,
    val attachment: String? = null,
    val joined: Boolean = false,
    /** Places of files in the web version's text, just before this line. The app lists files under the note, and keeps the places. */
    val hidden: List<Hidden> = emptyList(),
    /** On the first line of a paragraph: a link that is alone on a line of it stays a word, and is not shown as a card. */
    val linkAsText: Boolean = false,
    val table: Table? = null,
) {
    val isAtom get() = kind == Kind.RULE || kind == Kind.ATTACHMENT || kind == Kind.TABLE
    val item get() = path.lastOrNull { it is Item } as Item?
}

data class Hidden(val attachment: String, val path: List<Box>)

/** Stands for a picture, a table or a rule, which has a line of its own. */
const val ATOM = '\uFFFC'

/** The text of a note. There is one entry in `lines` for each line of `text`. */
data class Doc(
    val text: String = "",
    val lines: List<Line> = listOf(Line()),
    val marks: List<Mark> = emptyList(),
    val tail: List<Hidden> = emptyList(),
) {
    val starts: IntArray by lazy {
        val out = IntArray(lines.size)
        var at = 0
        for (i in 1 until lines.size) { at = text.indexOf('\n', at) + 1; out[i] = at }
        out
    }

    val addresses: List<Mark> by lazy { findAddresses() }
    /** Links whose text is the address itself. */
    val bareLinks: List<Mark> by lazy { addresses + marks.filter { it.style == Style.LINK && it.noteId == null && isAddress(text.substring(it.start, it.end)) } }

    /** Links to other notes. */
    val noteLinks: List<Mark> by lazy { marks.filter { it.noteId != null } }

    /** The web address or the name of a note that is all there is on a line of a paragraph. */
    fun loneLink(line: Int): Mark? {
        if (lines[line].kind != Kind.PARAGRAPH) return null
        val (from, to) = startOf(line) to endOf(line)
        return (bareLinks + noteLinks).find { it.start >= from && it.end <= to && text.substring(from, it.start).isBlank() && text.substring(it.end, to).isBlank() }
    }

    /** The link that is shown as a card in the place of a line. */
    fun cardOf(line: Int): Mark? = if (lines[blockOf(line).first].linkAsText || isFolded(line)) null else loneLink(line)

    init { check(text.count { it == '\n' } + 1 == lines.size) { "${lines.size} lines do not fit the text" } }

    fun startOf(line: Int) = starts[line]
    fun endOf(line: Int) = if (line + 1 < lines.size) starts[line + 1] - 1 else text.length
    fun textOf(line: Int) = text.substring(startOf(line), endOf(line))
    fun lineAt(offset: Int): Int { val i = starts.binarySearch(offset); return if (i >= 0) i else -i - 2 }

    /** Whether the line is the first of its list item, the one that shows the bullet, number or box. */
    fun startsItem(line: Int): Boolean {
        val own = lines[line].item ?: return false
        return line == 0 || lines[line - 1].path.none { it.id == own.id }
    }

    /** Whether a closed section hides the line. */
    fun isFolded(line: Int): Boolean {
        val path = lines[line].path
        return path.withIndex().any { (i, box) -> box is Section && !box.open && (path.getOrNull(i + 1) is SectionBody) }
    }

    /** The lines that share the box with this id, around `line`. */
    fun linesOf(box: Int, line: Int): IntRange {
        fun has(i: Int) = lines[i].path.any { it.id == box }
        var from = line
        var to = line
        while (from > 0 && has(from - 1)) from--
        while (to < lines.lastIndex && has(to + 1)) to++
        return from..to
    }

    /** The first line of the paragraph or block of code that `line` is in, and its last. */
    fun blockOf(line: Int): IntRange {
        var from = line
        var to = line
        while (lines[from].joined) from--
        while (to < lines.lastIndex && lines[to + 1].joined) to++
        return from..to
    }

    fun number(line: Int): Int {
        val path = lines[line].path
        val at = path.indexOfLast { it is Item }
        val list = path[at - 1] as Numbers
        val items = linesOf(list.id, line).first..line
        return list.start - 1 + items.mapNotNull { i -> lines[i].path.getOrNull(at)?.id.takeIf { lines[i].path.getOrNull(at - 1)?.id == list.id } }.distinct().size
    }
}

private var lastId = 0
fun newId() = ++lastId

/** Which way a letter runs, or null for one that has no direction of its own. */
fun isRtl(c: Char): Boolean? = when (Character.getDirectionality(c)) {
    Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> true
    Character.DIRECTIONALITY_LEFT_TO_RIGHT -> if (Character.isLetter(c)) false else null
    else -> null
}
