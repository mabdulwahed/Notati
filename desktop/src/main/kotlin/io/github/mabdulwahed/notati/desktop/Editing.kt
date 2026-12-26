package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mabdulwahed.notati.text.*
import java.text.BreakIterator

/**
 * A note that is being written: its text, what is selected in it, and what can be undone. It turns keys and buttons into edits of `doc`,
 * and knows nothing of how the note is shown.
 */
class Editing(doc: Doc = Doc(), private val clock: () -> Long = System::currentTimeMillis) {
    var doc by mutableStateOf(doc)
        private set
    /** Where the selection was started, and where its moving end is, which has the cursor. */
    var anchor by mutableIntStateOf(0)
        private set
    var cursor by mutableIntStateOf(0)
        private set
    val start get() = minOf(anchor, cursor)
    val end get() = maxOf(anchor, cursor)
    /** Letters that an input method may still change. */
    var composing by mutableStateOf<IntRange?>(null)
        private set
    /** Goes up each time the cursor has to be brought into view. */
    var moves by mutableIntStateOf(0)
        private set

    /** The tables, whose cells are written in one at a time. */
    val cells = Cells(this)

    /** A note in the trash is only read. */
    var readOnly = false

    private class Snapshot(val doc: Doc, val anchor: Int, val cursor: Int, val cell: Cell?)
    private fun here() = Snapshot(doc, anchor, cursor, cells.open)
    private enum class Run { TYPING, DELETING, CELL }
    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()
    private var steps by mutableIntStateOf(0) // so that the buttons hear of the two above
    private var typing by mutableStateOf<Set<Style>?>(null) // styles chosen with nothing selected, for the next letters
    private var run: Run? = null
    private var lastTyped = 0L

    val state: EditorState get() {
        steps
        val line = doc.lines[doc.lineAt(start)]
        return EditorState(
            styles = if (start == end) typing ?: doc.stylesAt(start) else Style.entries.filter { doc.hasStyle(it, start, end) }.toSet(),
            list = line.listKind(), heading = if (line.kind == Kind.HEADING) line.level else 0,
            quote = line.path.any { it is Quote }, code = line.kind == Kind.CODE, section = line.path.any { it is Section },
            align = line.align, link = doc.linkAt(start)?.takeIf { it.noteId == null }?.href, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
        )
    }

    fun load(new: Doc) {
        doc = new; anchor = 0; cursor = 0; composing = null; typing = null; run = null; cells.close()
        undo.clear(); redo.clear(); steps++
    }

    // ---- Selecting ----

    /** A place where the cursor can stand: not in a closed section, and not inside the name of a note. */
    private fun allowed(p: Int): Int {
        val at = p.coerceIn(0, doc.text.length)
        doc.noteLinks.find { it.start < at && it.end > at }?.let { return if (at - it.start < it.end - at) it.start else it.end }
        var line = doc.lineAt(at)
        if (!doc.isFolded(line)) return at
        while (line > 0 && doc.isFolded(line)) line--
        return doc.endOf(line)
    }

    fun select(anchor: Int, cursor: Int = anchor) {
        this.anchor = allowed(anchor); this.cursor = allowed(cursor)
        composing = null; typing = null; run = null; cells.close(); moves++
    }

    /** Moves the cursor. With `extend` the selection grows to it. */
    fun moveTo(p: Int, extend: Boolean) = select(if (extend) anchor else p, p)
    fun selectAll() = select(0, doc.text.length)
    fun selectLine(line: Int) = select(doc.startOf(line), doc.endOf(line))
    /** The picture, table or rule on a line. */
    fun selectAtom(line: Int) = select(doc.startOf(line), doc.startOf(line) + 1)

    /** The line whose picture, table or rule is all that is selected. */
    val atom: Int? get() = if (end != start + 1 || doc.text[start] != ATOM) null else doc.lineAt(start)

    fun wordAt(p: Int): IntRange {
        fun part(i: Int) = doc.text[i].let { it.isLetterOrDigit() || it == '_' || it == '\'' || Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
        val text = doc.text
        val at = if (p < text.length && part(p)) p else if (p > 0 && part(p - 1)) p - 1 else return p..minOf(p + 1, doc.endOf(doc.lineAt(p)))
        var (a, b) = at to at + 1
        while (a > 0 && part(a - 1)) a--
        while (b < text.length && part(b)) b++
        return a..b
    }

    /** The place after or before `p`, a letter with its marks or a whole emoji on. */
    fun next(p: Int): Int {
        if (p >= doc.text.length) return p
        val line = doc.lineAt(p)
        if (p == doc.endOf(line)) return doc.startOf((line + 1..doc.lines.lastIndex).firstOrNull { !doc.isFolded(it) } ?: return p)
        return doc.startOf(line) + letters(line).following(p - doc.startOf(line))
    }
    fun previous(p: Int): Int {
        if (p <= 0) return 0
        val line = doc.lineAt(p)
        if (p == doc.startOf(line)) return doc.endOf((line - 1 downTo 0).firstOrNull { !doc.isFolded(it) } ?: return p)
        return doc.startOf(line) + letters(line).preceding(p - doc.startOf(line))
    }
    private fun letters(line: Int) = BreakIterator.getCharacterInstance().apply { setText(doc.textOf(line)) }

    fun nextWord(p: Int): Int {
        val end = doc.endOf(doc.lineAt(p))
        if (p == end) return next(p)
        var at = p
        while (at < end && !doc.text[at].isWhitespace()) at++
        while (at < end && doc.text[at].isWhitespace()) at++
        return at
    }
    fun previousWord(p: Int): Int {
        val start = doc.startOf(doc.lineAt(p))
        if (p == start) return previous(p)
        var at = p
        while (at > start && doc.text[at - 1].isWhitespace()) at--
        while (at > start && !doc.text[at - 1].isWhitespace()) at--
        return at
    }

    // ---- Editing ----

    private fun remember() {
        if (readOnly) return
        undo.addLast(here())
        while (undo.size > 200) undo.removeFirst()
        redo.clear(); steps++
    }

    private fun show(to: Edited) {
        if (readOnly) return
        doc = to.doc
        anchor = to.start.coerceIn(0, doc.text.length); cursor = to.end.coerceIn(0, doc.text.length)
        moves++
    }

    /** An edit from a button or a key. */
    fun edit(change: (Doc, Int, Int) -> Edited) {
        val to = change(doc, start, end)
        composing = null; typing = null; run = null
        if (to.doc != doc) remember()
        show(to)
    }

    fun change(change: (Doc, Int, Int) -> Doc) = edit { d, a, b -> change(d, a, b).let { Edited(it, minOf(a, it.text.length), minOf(b, it.text.length)) } }

    /** An edit that leaves the cursor where it is and does not bring it into view, as when a task is ticked. */
    fun changeInPlace(change: (Doc) -> Doc) {
        val new = change(doc)
        if (new == doc || readOnly) return
        remember(); composing = null; run = null
        doc = new
        anchor = allowed(anchor); cursor = allowed(cursor)
    }

    /** Letters typed one after another are undone together, up to a space or a pause. */
    private fun goOn(kind: Run, ended: Boolean = false) {
        val now = clock()
        if (run != kind || now - lastTyped > 1200 || ended || undo.isEmpty()) remember() else { redo.clear(); steps++ }
        run = kind; lastTyped = now
    }

    /** The name of a note is taken out whole. */
    private fun whole(a: Int, b: Int): Pair<Int, Int> {
        var (from, to) = a to b
        if (a < b) for (m in doc.noteLinks) if (m.start < b && m.end > a) { from = minOf(from, m.start); to = maxOf(to, m.end) }
        return from to to
    }

    private var lastCell: Cell? = null
    /** Letters typed in a cell one after another are undone together. */
    fun writeCell(at: Cell, text: String) {
        val new = doc.changeTable(at.table) { it.with(at.row, at.column, text) }
        if (new == doc || readOnly) return
        goOn(Run.CELL, lastCell != at)
        lastCell = at; doc = new
    }
    fun leaveTable(line: Int, after: Boolean) = select(doc.startOf(line) + if (after) 1 else 0)

    /** Gives the links to notes the names they have now, which is no edit. The cursor stays between the same letters. */
    fun nameLinks(name: (String) -> String?) {
        val new = doc.nameLinks(name)
        if (new == doc) return
        val pairs = doc.noteLinks.zip(new.noteLinks)
        fun moved(p: Int) = (p + pairs.filter { (old, _) -> old.end <= p }.sumOf { (old, now) -> (now.end - now.start) - (old.end - old.start) }).coerceIn(0, new.text.length)
        val (a, b) = moved(anchor) to moved(cursor)
        doc = new; anchor = a; cursor = b; composing = null; run = null
    }

    /** Puts a link to a note in the text, or leads one that is there to it. */
    fun linkTo(id: String, name: String, instead: Mark?) =
        edit { d, a, b -> if (instead != null && instead in d.marks) Edited(d.relink(instead, id, name), minOf(a, instead.start)) else d.insertNoteLink(id, name, b) }

    fun type(text: String) {
        if (text == "\n") return enter()
        val at = composing
        val (a, b) = if (at != null) at.first to at.last else whole(start, end)
        composing = null
        put(a, b, text, at != null)
    }

    private fun put(a: Int, b: Int, text: String, composed: Boolean) {
        if (a == b && text.isEmpty()) return
        val ended = text.length == 1 && text[0].isWhitespace() && a == b
        val styles = typing
        val edited = (if (ended) doc.linkBefore(a) else doc).replace(a, b, text, styles)
        goOn(Run.TYPING, ended || a != b && !composed)
        show(edited)
        if (text.isNotEmpty()) typing = null
    }

    /** Letters of an input method that are not final yet. */
    fun compose(text: String) {
        val at = composing
        val (a, b) = if (at != null) at.first to at.last else whole(start, end)
        val styles = typing
        put(a, b, text, at != null)
        composing = if (text.isEmpty()) null else a..a + text.length
        if (text.isNotEmpty()) typing = styles
    }
    fun endComposing() { composing = null }

    fun enter() {
        composing = null
        val styles = typing
        goOn(Run.TYPING, true)
        val cleared = if (start < end) whole(start, end).let { (a, b) -> doc.replace(a, b, "") } else Edited(doc.linkBefore(start), start)
        show(cleared.doc.enter(cleared.start, styles))
        run = null
    }

    /** A new row in the same paragraph. */
    fun lineBreak() {
        val line = doc.lines[doc.lineAt(start)]
        if (line.kind == Kind.CODE || line.kind == Kind.SUMMARY || line.isAtom) return enter()
        edit { d, a, b ->
            val out = d.replace(a, b, "\n")
            val row = out.doc.lineAt(out.start)
            if (row == 0 || out.doc.lines[row].isAtom) return@edit out
            val above = out.doc.lines[row - 1]
            Edited(out.doc.copy(lines = out.doc.lines.mapIndexed { i, l -> if (i == row) above.copy(joined = true, hidden = l.hidden) else if (i == row - 1) line.copy(hidden = l.hidden) else l }).tidy(), out.start)
        }
    }

    private fun deleteSelected() {
        val i = atom
        if (i != null) return edit { d, a, _ ->
            val line = d.lines[i]
            val out = line.attachment?.let(d::withoutPicture) ?: line.table?.let { d.withoutTable(it.id) } ?: d.replace(a, a + 1, "").doc
            Edited(out, if (out.lines.size < d.lines.size) maxOf(0, a - 1) else a)
        }
        edit { d, a, b -> whole(a, b).let { (x, y) -> d.replace(x, y, "") } }
    }

    fun backspace(word: Boolean = false) {
        if (start != end) return deleteSelected()
        val at = cursor
        val line = doc.lineAt(at)
        if (at > doc.startOf(line) && doc.lines[line].isAtom) return selectAtom(line)
        doc.backspace(at)?.let { to -> return edit { _, _, _ -> to } }
        if (at == 0) return
        if (at == doc.startOf(line)) {
            val above = doc.lineAt(previous(at))
            if (doc.lines[above].isAtom) {
                // An empty line after a picture goes. Otherwise the picture is selected first, so that it is not deleted by surprise.
                if (doc.startOf(line) == doc.endOf(line) && !doc.lines[line].isAtom) return edit { d, _, _ -> Edited(d.replace(at - 1, at, "").doc, at - 1) }
                return selectAtom(above)
            }
        }
        val from = if (word) previousWord(at) else if (at == doc.startOf(line)) at - 1 else lastLetter(at)
        deleteLetters(from, at)
    }

    /** A mark on an Arabic letter is taken off by itself, but an emoji goes as a whole. */
    private fun lastLetter(at: Int): Int {
        val from = previous(at)
        return if ((from until at).any { doc.text[it].isSurrogate() || doc.text[it] == '\u200d' || doc.text[it] == '\ufe0f' }) from else at - 1
    }

    fun delete(word: Boolean = false) {
        if (start != end) return deleteSelected()
        val at = cursor
        if (at == doc.text.length) return
        val line = doc.lineAt(at)
        if (doc.lines[line].isAtom && at == doc.startOf(line)) return selectAtom(line)
        if (at == doc.endOf(line)) {
            if (doc.isFolded(line + 1)) return
            if (doc.lines[line + 1].isAtom && doc.startOf(line) != at) return selectAtom(line + 1)
        }
        deleteLetters(at, if (word) nextWord(at) else next(at))
    }

    private fun deleteLetters(a: Int, b: Int) {
        val (from, to) = whole(a, b)
        val edited = doc.replace(from, to, "")
        goOn(Run.DELETING)
        show(edited)
    }

    fun toggle(style: Style) {
        if (start != end) return change { d, a, b -> d.setStyle(style, a, b, !d.hasStyle(style, a, b)) }
        val now = typing ?: doc.stylesAt(start)
        typing = if (style in now) now - style else if (style == Style.CODE) setOf(style) else now + style - Style.CODE
    }

    /** Moves the items of a list that are selected in or out. False outside a list. */
    fun indent(out: Boolean): Boolean {
        val lines = doc.lineAt(start)..doc.lineAt(end)
        val items = lines.filter { doc.startsItem(it) }.ifEmpty { listOf(lines.first) }.filter { doc.lines[it].item != null }
        if (items.isEmpty()) return false
        edit { d, a, b -> Edited(items.fold(d) { now, i -> (if (out) now.outdentItem(i) else now.indentItem(i)) ?: now }, a, b) }
        return true
    }

    /** Makes a link of what is selected, changes the one at the cursor, or writes the address itself. An empty address takes the link off. */
    fun link(typed: String) = edit { d, a, b ->
        val here = d.linkAt(a)?.takeIf { it.noteId == null }
        val (from, to) = if (a < b) a to b else if (here != null) here.start to here.end else a to b
        val url = if (typed.isBlank()) null else toUrl(typed)
        when {
            from < to -> Edited(d.setStyle(Style.LINK, from, to, false).let { if (url == null) it else it.setStyle(Style.LINK, from, to, true, url) }, a, b)
            url == null -> Edited(d, a, b)
            else -> d.replace(a, a, typed.trim()).let { Edited(it.doc.setStyle(Style.LINK, it.start - typed.trim().length, it.start, true, url), it.start) }
        }
    }

    fun insert(piece: Doc) = edit { d, a, b -> d.insertDoc(a, b, piece) }

    fun undo() = step(undo, redo)
    fun redo() = step(redo, undo)
    private fun step(from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>) {
        val last = from.removeLastOrNull() ?: return
        to.addLast(here())
        doc = last.doc; anchor = last.anchor; cursor = last.cursor
        composing = null; typing = null; run = null; steps++
        if (last.cell == null) { cells.close(); moves++ } else cells.open(last.cell)
    }
}
