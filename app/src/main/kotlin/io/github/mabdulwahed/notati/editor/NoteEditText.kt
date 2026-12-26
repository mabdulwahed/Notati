package io.github.mabdulwahed.notati.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextDirectionHeuristic
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.AlignmentSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.ui.TextLook
import io.github.mabdulwahed.notati.ui.pairedTypeface
import io.github.mabdulwahed.notati.text.*
import kotlin.math.abs

/**
 * The editor of a note's text. `doc` says what the note is; this view shows it, and turns what is typed into edits of it.
 * One line break more than the note has stands at the end of the shown text, because Android does not draw a bullet in an empty last line.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class NoteEditText(context: Context, private val colors: EditorColors, private val textLook: TextLook = TextLook()) : EditText(context) {
    var doc = Doc()
        private set
    var state = EditorState()
        private set
    var onEdit: (Doc) -> Unit = {}
    var onState: (EditorState) -> Unit = {}
    var onOpenLink: (String) -> Unit = {}
    var onOpenPicture: (String) -> Unit = {}
    /** Whether a pen that moves over this picture wants to draw on it. */
    var drawable: (String) -> Boolean = { false }
    var onHoldPicture: (String) -> Unit = {}
    /** A long press on a link. */
    var onHoldLink: (Mark) -> Unit = {}
    /** What is known about the page at an address. Call `refresh` when there is more. */
    var previewOf: (String) -> LinkPreview? = { null }
    /** What there is to say of another note, by its id. Call `refresh` when that changes. */
    var noteOf: (String) -> LinkedNote = { LinkedNote(LinkedNote.State.GONE) }
    /** The button on the card of a deleted note. */
    var onRestoreNote: (String) -> Unit = {}
    /** The link whose menu is open. If it is a card, it has a frame. */
    var heldLink: Mark? = null
        set(value) { field = value; invalidate() }
    /** The picture of an attachment, or null while it is not there yet. Call `pictureReady` when it is. */
    var pictureOf: (String) -> Bitmap? = { null }

    /** A press on a cell of a table, and a long one. */
    var onOpenCell: (Cell) -> Unit = {}
    var onHoldCell: (Cell) -> Unit = {}
    /** The cell that a field lies over. */
    var openCell: Cell? = null
        set(value) { field = value; value?.let(::bringCell); invalidate() }
    /** Called each time the text is shown anew. */
    var onShown: () -> Unit = {}
    /** How far a wide table goes over the sides of the text. */
    var beyond = 0f

    /** A deleted note can be read, and its sections folded, but not written in. */
    var readOnly = false
        set(value) { field = value; if (value) { keyListener = null; showSoftInputOnFocus = false; isCursorVisible = false } }

    /** On paper a link can't be pressed, so its address is there whole, without a card. */
    var plain = false

    /** Shown in an empty note. The text always ends with a line break of its own, so Android never shows a hint by itself. */
    var emptyHint = ""

    private class Snapshot(val doc: Doc, val start: Int, val end: Int)
    /** `sites` are the addresses that are shown short. Their spans come after those of the marks in `letters`. */
    private class Shown(val look: Look, val spans: List<Any>, val marks: List<Mark>, val letters: List<Any>, val sites: List<Mark>, val preview: LinkPreview?, val notes: List<LinkedNote>)

    private val dp = resources.displayMetrics.density
    private val shown = ArrayList<Shown?>()
    private var own = false // the text is being changed by this class
    private var ready = false
    private var typing: Set<Style>? = null // styles chosen with nothing selected, for the next letters
    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()
    private var lastTyped = 0L
    private val pictureVersions = HashMap<String, Int>()
    /** Where lines without letters at the top start. */
    var startRtl = true
        set(value) { if (field != value) { field = value; if (ready) render() } }

    // Android asks about each paragraph by itself. One without letters goes the way of the last one before it.
    private inner class Direction : TextDirectionHeuristic {
        var last = true
        private fun find(count: Int, letter: (Int) -> Char): Boolean {
            for (i in 0 until count) isRtl(letter(i))?.let { last = it; return it }
            return last
        }
        override fun isRtl(array: CharArray, start: Int, count: Int) = find(count) { array[start + it] }
        override fun isRtl(cs: CharSequence, start: Int, count: Int) = find(count) { cs[start + it] }
    }
    private val direction = Direction()
    override fun getTextDirectionHeuristic(): TextDirectionHeuristic = @Suppress("UNNECESSARY_SAFE_CALL") (direction ?: android.text.TextDirectionHeuristics.FIRSTSTRONG_RTL)

    init {
        background = null
        setPadding(0, 0, 0, 0)
        textDirection = TEXT_DIRECTION_FIRST_STRONG_RTL // where the direction above is not asked for
        gravity = Gravity.START or Gravity.TOP
        setTextColor(colors.text)
        setHintTextColor(colors.faint)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * textLook.arabic / 100)
        if (textLook.paired) typeface = pairedTypeface(context)
        highlightColor = (colors.fill and 0xffffff) or 0x55000000
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        setEditableFactory(object : Editable.Factory() {
            // Android lays lines out once more after it has told the listeners of a change.
            override fun newEditable(source: CharSequence): Editable = NoteText(source) { if (!own) settle(it) }
        })
        addTextChangedListener(Watcher())
        ready = true
        load(Doc())
    }

    fun load(new: Doc) {
        own = true
        doc = new
        shown.clear()
        repeat(new.lines.size) { shown += null }
        undo.clear(); redo.clear(); typing = null
        val text = SpannableStringBuilder(new.text).append('\n')
        paint(text)
        setText(text, BufferType.EDITABLE)
        own = false
        tell()
        onShown()
    }

    fun pictureReady(id: String) {
        pictureVersions[id] = (pictureVersions[id] ?: 0) + 1
        render()
    }

    fun refresh() = render()

    /** Gives the links to notes the names they have now, which is no edit. */
    fun nameLinks(name: (String) -> String?) {
        val new = doc.nameLinks(name)
        if (new != doc) {
            val a = selection().first
            commitTyping()
            // The cursor stays between the same letters.
            val longer = doc.noteLinks.zip(new.noteLinks).filter { (old, _) -> old.end <= a }.sumOf { (old, now) -> (now.end - now.start) - (old.end - old.start) }
            show(new)
            setSelection((a + longer).coerceIn(0, new.text.length))
        }
        render()
    }

    // ---- Edits ----

    /** An edit from the toolbar. */
    fun edit(change: (Doc, Int, Int) -> Edited) {
        val (a, b) = selection()
        commitTyping()
        apply(change(doc, a, b), Snapshot(doc, a, b))
        lastTyped = 0
    }

    fun change(change: (Doc, Int, Int) -> Doc) = edit { d, a, b -> change(d, a, b).let { Edited(it, minOf(a, it.text.length), minOf(b, it.text.length)) } }

    /** An edit that leaves the cursor and the page where they are. */
    fun editDoc(change: (Doc) -> Doc) {
        val new = change(doc)
        if (new == doc) return
        val (a, b) = selection()
        remember(Snapshot(doc, a, b))
        lastTyped = 0
        showInPlace(new)
    }

    private var lastCell: Cell? = null
    /** Letters typed in a cell one after another are undone together. */
    fun writeCell(at: Cell, text: String) {
        val new = doc.changeTable(at.table) { it.with(at.row, at.column, text) }
        if (new == doc) return
        val now = System.currentTimeMillis()
        if (now - lastTyped > 1200 || lastCell != at || undo.isEmpty()) { val (a, b) = selection(); remember(Snapshot(doc, a, b)) } else redo.clear()
        lastTyped = now; lastCell = at
        showInPlace(new)
    }

    private fun showInPlace(new: Doc) {
        show(new)
        tell()
        onEdit(doc)
    }

    fun toggle(style: Style) {
        val (a, b) = selection()
        if (a != b) return change { d, x, y -> d.setStyle(style, x, y, !d.hasStyle(style, x, y)) }
        val now = typing ?: doc.stylesAt(a)
        typing = if (style in now) now - style else if (style == Style.CODE) setOf(style) else now + style - Style.CODE
        tell()
    }

    fun undo() = step(undo, redo)
    fun redo() = step(redo, undo)
    private fun step(from: ArrayDeque<Snapshot>, to: ArrayDeque<Snapshot>) {
        val last = from.removeLastOrNull() ?: return
        val (a, b) = selection()
        commitTyping()
        to.addLast(Snapshot(doc, a, b))
        apply(Edited(last.doc, last.start, last.end), null)
        lastTyped = 0
    }

    /** What the keyboard is still composing is final before the text changes in another way. */
    private fun commitTyping() {
        text?.let { android.view.inputmethod.BaseInputConnection.removeComposingSpans(it) }
        context.getSystemService(InputMethodManager::class.java)?.restartInput(this)
    }

    private fun selection(): Pair<Int, Int> {
        val (a, b) = selectionStart to selectionEnd
        val n = doc.text.length
        return minOf(a, b).coerceIn(0, n) to maxOf(a, b).coerceIn(0, n)
    }

    private fun apply(to: Edited, before: Snapshot?) {
        if (before != null && to.doc != doc) remember(before)
        beginBatchEdit()
        show(to.doc)
        setSelection(to.start.coerceAtMost(doc.text.length), to.end.coerceAtMost(doc.text.length))
        endBatchEdit()
        typing = null
        tell()
        onEdit(doc)
        bringPointIntoView(selectionEnd)
    }

    private fun remember(s: Snapshot) {
        undo.addLast(s)
        while (undo.size > 200) undo.removeFirst()
        redo.clear()
    }

    private inner class Watcher : TextWatcher {
        private var start = 0
        private var removed = 0
        private var before: Snapshot? = null

        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
            direction.last = directionBefore(doc.lineAt(start.coerceAtMost(doc.text.length)))
            if (!own) { val (a, b) = selection(); before = Snapshot(doc, a, b) }
        }

        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) { this.start = start; removed = before; added = s.subSequence(start, start + count).toString() }
        private var added = ""

        override fun afterTextChanged(s: Editable) {
            if (own) return
            val old = doc.text
            var a = start.coerceAtMost(old.length)
            var b = (start + removed).coerceIn(a, old.length)
            var new = added
            // The keyboard often puts a whole word again to add a letter. Only what differs is an edit.
            while (a < b && new.isNotEmpty() && old[a] == new[0]) { a++; new = new.drop(1) }
            while (b > a && new.isNotEmpty() && old[b - 1] == new.last()) { b--; new = new.dropLast(1) }
            // The name of a note is taken out whole, and the keyboard can't change letters in it.
            val within = doc.noteLinks.any { it.start <= a && it.end >= b && a < b && (it.start < a || it.end > b) }
            if (a < b) for (m in doc.noteLinks) if (m.start < b && m.end > a) { a = minOf(a, m.start); b = maxOf(b, m.end) }
            if (a == b && new.isEmpty() || within && new.isNotEmpty()) { own = true; put(s, doc.text); render(); own = false; return }
            val styles = typing
            val ended = new.length == 1 && a == b && new[0].isWhitespace()
            val linked = if (ended) doc.linkBefore(a) else doc
            val edited = if (new == "\n" && a == b) linked.enter(a, styles) else linked.replace(a, b, new, styles)
            val now = System.currentTimeMillis()
            // Letters typed one after another are undone together, up to a space or a pause.
            if (now - lastTyped > 1200 || lastCell != null || ended || new.isEmpty() != wasDelete || undo.isEmpty()) before?.let(::remember) else redo.clear()
            lastCell = null
            wasDelete = new.isEmpty()
            lastTyped = now
            val cursor = selectionStart
            show(edited.doc)
            // The keyboard already put the cursor in its place, unless the edit became another one.
            if (cursor != edited.start && (new == "\n" || s.length != old.length + 1 - (b - a) + new.length)) setSelection(edited.start.coerceAtMost(doc.text.length))
            if (typing != null && new.isNotEmpty()) typing = null
            tell()
            onEdit(doc)
        }
    }
    private var wasDelete = false

    /** Backspace where a line starts. Returns whether it was handled here. */
    private fun backspace(): Boolean {
        if (selectionStart != selectionEnd) return false
        val at = selectionStart
        if (at > doc.text.length) return false
        val edited = doc.backspace(at) ?: return at == 0
        apply(edited, Snapshot(doc, at, at))
        lastTyped = 0
        return true
    }

    override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
        val inner = super.onCreateInputConnection(info) ?: return null
        return object : InputConnectionWrapper(inner, false) {
            override fun deleteSurroundingText(before: Int, after: Int) = if (before == 1 && after == 0 && backspace()) true else super.deleteSurroundingText(before, after)
            override fun deleteSurroundingTextInCodePoints(before: Int, after: Int) =
                if (before == 1 && after == 0 && backspace()) true else super.deleteSurroundingTextInCodePoints(before, after)
        }
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (readOnly) return super.onKeyDown(code, event)
        if (code == KeyEvent.KEYCODE_DEL && event.hasNoModifiers() && backspace()) return true
        if (event.isCtrlPressed) when (code) {
            KeyEvent.KEYCODE_Z -> { if (event.isShiftPressed) redo() else undo(); return true }
            KeyEvent.KEYCODE_Y -> { redo(); return true }
            KeyEvent.KEYCODE_B -> { toggle(Style.BOLD); return true }
            KeyEvent.KEYCODE_I -> { toggle(Style.ITALIC); return true }
            KeyEvent.KEYCODE_U -> { toggle(Style.UNDERLINE); return true }
        }
        return super.onKeyDown(code, event)
    }

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        android.R.id.undo, android.R.id.redo, android.R.id.cut, android.R.id.paste, android.R.id.pasteAsPlainText -> readOnly || when (id) {
            android.R.id.undo -> { undo(); true }
            android.R.id.redo -> { redo(); true }
            android.R.id.cut -> super.onTextContextMenuItem(id)
            else -> super.onTextContextMenuItem(android.R.id.pasteAsPlainText)
        }
        else -> super.onTextContextMenuItem(id)
    }

    override fun onSelectionChanged(start: Int, end: Int) {
        super.onSelectionChanged(start, end)
        if (!ready || own) return
        val n = doc.text.length
        if (text.length != n + 1) return // in the middle of an edit
        fun allowed(p: Int): Int {
            if (p > n) return n
            doc.noteLinks.find { it.start < p && it.end > p }?.let { return if (start == end) (if (p - it.start < it.end - p) it.start else it.end) else if (p == minOf(start, end)) it.start else it.end }
            var line = doc.lineAt(p)
            if (!doc.isFolded(line)) return p
            // In a closed section: the end of its title.
            while (line > 0 && doc.isFolded(line)) line--
            return doc.endOf(line)
        }
        val (a, b) = allowed(start) to allowed(end)
        if (a != start || b != end) { setSelection(a, b); return }
        if (System.currentTimeMillis() - lastTyped > 50) typing = null
        tell()
        followCursor()
    }

    override fun onFocusChanged(focused: Boolean, way: Int, from: android.graphics.Rect?) {
        super.onFocusChanged(focused, way, from)
        if (ready) followCursor()
    }

    /** The address the cursor is at, which is shown whole so that it can be changed. The others are shown as the names of their sites. */
    private fun addressAtCursor(): Mark? {
        if (!isFocused || readOnly) return null
        val (a, b) = selection()
        return doc.bareLinks.find { it.start <= b && it.end >= a } ?: doc.cardOf(doc.lineAt(a)) // it may have spaces around it
    }
    private var whole: Mark? = null
    private var following = false
    private fun followCursor() {
        if (following || addressAtCursor() == whole) return
        following = true
        // Not in the middle of a change of the text or its layout
        post { following = false; if (addressAtCursor() != whole) render() }
    }

    private fun tell() {
        if (!ready) return
        val (a, b) = selection()
        val line = doc.lines[doc.lineAt(a)]
        val now = EditorState(
            styles = if (a == b) typing ?: doc.stylesAt(a) else Style.entries.filter { doc.hasStyle(it, a, b) }.toSet(),
            list = line.listKind(), heading = if (line.kind == Kind.HEADING) line.level else 0,
            quote = line.path.any { it is Quote }, code = line.kind == Kind.CODE, section = line.path.any { it is Section },
            align = line.align, link = doc.linkAt(a)?.takeIf { it.noteId == null }?.href, canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
        )
        if (now != state) { state = now; onState(now) }
    }

    // ---- Showing the note ----

    private fun show(new: Doc) {
        val old = doc
        val (from, same) = difference(old.text, new.text)
        val first = old.lineAt(from)
        val gone = first..old.lineAt(old.text.length - same)
        val made = first..new.lineAt(new.text.length - same)
        own = true
        val s = text
        for (i in gone) shown[i]?.let { for (span in it.spans + it.letters) s.removeSpan(span) }
        shown.subList(gone.first, gone.last + 1).clear()
        shown.addAll(first, List(made.count()) { null })
        doc = new
        put(s, new.text)
        paint(s)
        own = false
        onShown()
    }

    /** Makes the shown text that of the note, touching only what differs. */
    private fun put(s: Editable, note: String) {
        val want = note + "\n"
        val (from, same) = difference(s, want)
        if (from == s.length && s.length == want.length) return
        s.replace(from, s.length - same, want, from, want.length - same)
    }

    /** How many letters two texts share at the start, and then at the end. */
    private fun difference(a: CharSequence, b: CharSequence): Pair<Int, Int> {
        val short = minOf(a.length, b.length)
        var from = 0
        while (from < short && a[from] == b[from]) from++
        var same = 0
        while (same < short - from && a[a.length - 1 - same] == b[b.length - 1 - same]) same++
        return from to same
    }

    private fun render() { val was = own; own = true; paint(text); own = was }

    private fun directionBefore(line: Int): Boolean {
        for (i in line - 1 downTo 0) (doc.startOf(i)..<doc.endOf(i)).firstNotNullOfOrNull { isRtl(doc.text[it]) }?.let { return it }
        return startRtl
    }

    private fun paint(s: Spannable) {
        var rtl = startRtl
        val marks = arrayOfNulls<MutableList<Mark>>(doc.lines.size)
        for (m in doc.marks + doc.addresses) for (i in doc.lineAt(m.start)..doc.lineAt(m.end)) {
            val from = doc.startOf(i)
            val a = maxOf(m.start, from)
            val b = minOf(m.end, doc.endOf(i))
            if (a < b) (marks[i] ?: mutableListOf<Mark>().also { marks[i] = it }) += m.copy(start = a - from, end = b - from)
        }
        whole = addressAtCursor()
        val sites = arrayOfNulls<MutableList<Mark>>(doc.lines.size)
        if (!plain) for (m in doc.bareLinks) if (m != whole) {
            val i = doc.lineAt(m.start)
            if (doc.cardOf(i) == m) continue
            val from = doc.startOf(i)
            (sites[i] ?: mutableListOf<Mark>().also { sites[i] = it }) += m.copy(start = m.start - from, end = m.end - from)
        }
        for (i in doc.lines.indices) {
            val (from, to) = doc.startOf(i) to doc.endOf(i)
            val before = rtl
            for (p in from..<to) { rtl = isRtl(doc.text[p]) ?: continue; break }
            val look = lookOf(i, rtl)
            // A card stands for all of its line. Where another span ended in the line, Android would draw it once more.
            val wanted = if (look.card) emptyList() else marks[i].orEmpty()
            val short = sites[i].orEmpty()
            val card = if (look.card) doc.cardOf(i) else null
            val preview = card?.let { m -> m.noteId?.let { LinkPreview(doc.text.substring(m.start, m.end), null, noteOf(it).about) } ?: previewOf(m.href!!) }
            val notes = marks[i].orEmpty().mapNotNull { m -> m.noteId?.let(noteOf) }
            val old = shown[i]
            // A letter typed beside one like it can leave the spans of the lines there a letter off.
            val inPlace = old != null && s.getSpanStart(old.spans[0]) == from && s.getSpanEnd(old.spans[0]) == to + 1 &&
                old.letters.withIndex().all { (k, span) -> (if (k < old.marks.size) old.marks[k] else old.sites[k - old.marks.size]).let { s.getSpanStart(span) == from + it.start && s.getSpanEnd(span) == from + it.end } }
            if (inPlace && old.look == look && old.marks == wanted && old.sites == short && old.preview == preview && old.notes == notes) continue
            direction.last = before
            old?.let { for (span in it.letters) s.removeSpan(span) }
            val spans = if (inPlace && old.look == look && old.preview == preview && old.notes == notes) old.spans else {
                old?.let { for (span in it.spans) s.removeSpan(span) }
                respanned = true
                buildList {
                    add(LineSpan(look, colors, dp, textLook.latin) to (to + 1))
                    if (look.align != null) add(AlignmentSpan.Standard(look.align) to (to + 1))
                    val table = look.table
                    if (table != null && !look.folded) add(TableSpan(TableGrid(table, maxOf(1, layoutWidth() - (look.indent * dp).toInt()), look.rtl, colors, dp, plain, ::cellPaint), dp) to to)
                    else if (doc.lines[i].isAtom) add(AtomSpan(look, look.picture?.let(pictureOf), maxOf(1, layoutWidth() - (look.indent * dp).toInt()), colors, dp) to to)
                    if (card != null) add(cardSpan(siteOf(card.href!!), preview, layoutWidth() - (look.indent * dp).toInt(), card.noteId?.let(noteOf)) to to)
                }.map { (span, end) -> s.setSpan(span, from, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); span }
            }
            val letters = wanted.map { m -> m to m.noteId?.let(noteOf).let { note -> if (note?.state == LinkedNote.State.LOCKED && card == null) LockedSpan(icon(R.drawable.ic_lock, colors.accent), resources.getBoolean(R.bool.rtl), colors.accent) else LetterSpan(m.style, m.href, colors, note) } } + short.map { m -> m to SiteSpan(siteOf(m.href!!), layoutWidth() - (look.indent * dp).toInt()) }
            for ((m, span) in letters) s.setSpan(span, from + m.start, from + m.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            shown[i] = Shown(look, spans, wanted, letters.map { it.second }, short, preview, notes)
        }
        settle(s)
    }

    /** The layout does not say which line it asks the direction of, so a line without letters can end up on the wrong side. It is laid out again. */
    private fun settle(s: Spannable) {
        val layout = layout ?: return
        if (layout.text.length != s.length || s !== text || s.length != doc.text.length + 1) return
        for (i in doc.lines.indices) {
            val look = shown[i]!!.look
            val from = doc.startOf(i)
            if ((layout.getParagraphDirection(layout.getLineForOffset(from)) < 0) == look.rtl) continue
            // Setting a span that is already there lays the line out twice, and the lines after it are asked in between.
            s.removeSpan(shown[i]!!.spans[0])
            direction.last = look.rtl
            s.setSpan(shown[i]!!.spans[0], from, doc.endOf(i) + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun lookOf(i: Int, rtl: Boolean): Look {
        val line = doc.lines[i]
        var indent = 0
        val bars = mutableListOf<Int>()
        for (box in line.path) when (box) {
            is Quote -> { bars += indent; indent += 18 }
            is Item -> indent += MARKER_WIDTH
            is SectionBody -> indent += 10
            else -> Unit
        }
        val marker: Marker? = when {
            line.kind == Kind.SUMMARY && !line.joined -> Marker.Fold((line.path.last() as Section).open)
            line.joined || !doc.startsItem(i) -> null
            else -> when (line.listKind()) {
                ListKind.BULLETS -> Marker.Bullet
                ListKind.NUMBERS -> Marker.Number("${doc.number(i)}.")
                ListKind.TASKS -> Marker.Check(line.item!!.checked == true)
                null -> null
            }
        }
        if (line.kind == Kind.SUMMARY) indent += MARKER_WIDTH - 6
        if (line.kind == Kind.CODE) indent += 12
        return Look(
            kind = line.kind, level = line.level, indent = indent, marker = marker, bars = bars, folded = doc.isFolded(i),
            done = line.item?.checked == true, rtl = rtl,
            align = when (line.align) {
                "center" -> Layout.Alignment.ALIGN_CENTER
                "left" -> if (rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL
                "right" -> if (rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE
                else -> null
            },
            picture = line.attachment, pictureVersion = pictureVersions[line.attachment] ?: 0,
            firstOfCode = line.kind == Kind.CODE && !line.joined, lastOfCode = line.kind == Kind.CODE && doc.lines.getOrNull(i + 1)?.joined != true,
            card = !plain && doc.cardOf(i).let { it != null && it != whole && it.noteId?.let(noteOf)?.state != LinkedNote.State.GONE },
            table = line.table,
        )
    }

    private fun icon(id: Int, color: Int) = context.getDrawable(id)!!.mutate().apply { setTint(color) }

    private fun cardSpan(site: String, preview: LinkPreview?, width: Int, note: LinkedNote?): CardSpan {
        fun paint(size: Float, color: Int, weight: Int, rtl: Boolean) = TextPaint(paint).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size * textLook.arabic / 100, resources.displayMetrics) * if (rtl) 1f else textLook.latin
            this.color = color
            typeface = if (textLook.paired) pairedTypeface(context, weight) else Typeface.create(this@NoteEditText.typeface, weight, false)
        }
        val titleRtl = preview?.title?.firstNotNullOfOrNull(::isRtl) ?: false
        val (rtl, small) = resources.getBoolean(R.bool.rtl) to paint(13f, colors.faint, 400, note != null)
        if (note == null) return CardSpan(site, preview, icon(R.drawable.ic_globe, colors.faint), maxOf(1, width), rtl, paint(15f, colors.text, 500, titleRtl), small, colors, dp)
        val gone = note.state == LinkedNote.State.TRASHED
        val soft = (colors.fill and 0xffffff) or 0x2a000000
        val picture = when (note.state) { LinkedNote.State.TRASHED -> R.drawable.ic_trash_2; LinkedNote.State.LOCKED -> R.drawable.ic_lock; else -> R.drawable.ic_notebook_text }
        return CardSpan(
            site, preview, icon(picture, if (gone) colors.faint else colors.accent), maxOf(1, width), rtl, paint(16f, if (gone) colors.faint else colors.text, 600, titleRtl), small, colors, dp, low = true,
            tile = if (gone) colors.code else soft, action = if (gone && !readOnly) CardAction(context.getString(R.string.restore), paint(14f, colors.accent, 500, rtl), soft) else null,
        )
    }

    private fun layoutWidth() = (if (width > 0) width else resources.displayMetrics.widthPixels - (36 * dp).toInt()) - totalPaddingLeft - totalPaddingRight

    /** The height and the number of rows at the last drawing. */
    private var drawn = 0 to 0
    /** Whether something other than letters changed since then, such as a table that got its place. */
    private var respanned = false

    /**
     * Android keeps the drawn text in blocks, and moves those below a change only when the number of rows changed. When a row got higher,
     * as with a table or a picture, they would stay where they were, under it. All blocks are drawn anew then.
     */
    private fun redrawMoved() {
        val now = (layout ?: return).let { it.height to it.lineCount }
        // Setting the shadow, which stays none, is the public way to have Android forget the blocks.
        if (respanned || now.first != drawn.first && now.second == drawn.second) setShadowLayer(0f, 0f, 0f, 0)
        drawn = now; respanned = false
    }

    override fun onDraw(canvas: Canvas) {
        redrawMoved()
        if (doc.text.isEmpty() && doc.lines.single() == Line() && layout != null) {
            paint.color = colors.faint
            val x = totalPaddingLeft + if (startRtl) layoutWidth() - paint.measureText(emptyHint) else 0f
            canvas.drawText(emptyHint, x, (totalPaddingTop + layout.getLineBaseline(0)).toFloat(), paint)
        }
        super.onDraw(canvas)
        drawTables(canvas)
        val layout = layout ?: return
        val held = heldLink?.takeIf { it.start < doc.text.length && doc.cardOf(doc.lineAt(it.start)) == it } ?: return
        val row = layout.getLineForOffset(held.start)
        val card = text.getSpans(held.start, held.end, CardSpan::class.java).firstOrNull() ?: return
        val (x, y) = totalPaddingLeft + layout.getLineLeft(row) to (totalPaddingTop + layout.getLineBaseline(row)).toFloat()
        frame.color = colors.accent; frame.strokeWidth = 2 * dp
        canvas.drawRoundRect(x, y - card.height, x + card.width, y, CardSpan.CORNER * dp, CardSpan.CORNER * dp, frame)
    }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    // ---- Tables ----

    /** How far wide tables are moved sideways. */
    private val moved = HashMap<Int, Float>()

    internal fun cellPaint(text: String, head: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        val rtl = text.firstNotNullOfOrNull(::isRtl) ?: true
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * textLook.arabic / 100, resources.displayMetrics) * if (rtl) 1f else textLook.latin
        color = colors.text
        typeface = if (textLook.paired) pairedTypeface(context, if (head) 600 else 400) else Typeface.create(Typeface.DEFAULT, if (head) 600 else 400, false)
    }

    /** The table on a line, and where its top left corner is in this view. */
    private fun gridOn(line: Int): Triple<TableGrid, Float, Float>? {
        val grid = (shown[line]?.spans?.firstOrNull { it is TableSpan } as TableSpan?)?.grid ?: return null
        val row = (layout ?: return null).getLineForOffset(doc.startOf(line))
        return Triple(grid, totalPaddingLeft + layout.getLineLeft(row), (totalPaddingTop + layout.getLineBaseline(row) - grid.height).toFloat())
    }
    private fun lineOf(table: Int) = doc.lines.indexOfFirst { it.table?.id == table }
    private fun movedBy(grid: TableGrid) = (moved[grid.table.id] ?: 0f).coerceIn(0f, grid.reach)

    private fun drawTables(canvas: Canvas) {
        for (i in doc.lines.indices) if (doc.lines[i].table != null) {
            val (grid, x, y) = gridOn(i) ?: continue
            canvas.save()
            canvas.translate(x, y)
            grid.draw(canvas, movedBy(grid), openCell?.takeIf { it.table == grid.table.id }?.let { it.row to it.column }, beyond)
            canvas.restore()
        }
    }

    /** Where a cell is in this view, and how far below its top the text starts. */
    internal fun placeOf(cell: Cell): Pair<android.graphics.RectF, Float>? {
        val (grid, x, y) = lineOf(cell.table).takeIf { it >= 0 }?.let(::gridOn) ?: return null
        if (cell.row >= grid.table.rows.size || cell.column >= grid.table.columns) return null
        return grid.cell(cell.row, cell.column, movedBy(grid)).apply { offset(x, y) } to grid.insetOf(cell.row, cell.column)
    }

    private fun bringCell(cell: Cell) {
        val (grid) = lineOf(cell.table).takeIf { it >= 0 }?.let(::gridOn) ?: return
        moved[cell.table] = grid.toShow(cell.column, movedBy(grid))
    }

    /** Where the rows of letters and of tables end, for a page of paper to end there. */
    val rowEnds: List<Int> get() {
        val ends = (0 until lineCount).map { totalPaddingTop + layout.getLineBottom(it) }
        return (ends + doc.lines.indices.mapNotNull(::gridOn).flatMap { (grid, _, y) -> grid.ends.dropLast(1).map { y.toInt() + it } }).sorted()
    }

    private var swiped: TableGrid? = null
    private var speed: android.view.VelocityTracker? = null
    private var swipeX = 0f
    private val glide = android.widget.OverScroller(context)

    private fun moveTable(grid: TableGrid, to: Float) {
        moved[grid.table.id] = to.coerceIn(0f, grid.reach)
        invalidate()
        if (openCell != null) parent?.requestLayout()
    }

    /** A finger that goes sideways over a wide table moves it. */
    private fun swipe(grid: TableGrid, event: MotionEvent) {
        val way = if (grid.rtl) 1 else -1
        speed?.addMovement(event)
        if (event.actionMasked == MotionEvent.ACTION_MOVE) { moveTable(grid, movedBy(grid) + way * (event.x - swipeX)); swipeX = event.x }
        else if (event.actionMasked == MotionEvent.ACTION_UP) {
            speed?.computeCurrentVelocity(1000)
            glide.fling(movedBy(grid).toInt(), 0, (way * (speed?.xVelocity ?: 0f)).toInt(), 0, 0, grid.reach.toInt(), 0, 0)
            fun go() { if (glide.computeScrollOffset()) { moveTable(grid, glide.currX.toFloat()); postOnAnimation(::go) } }
            go()
        }
        if (event.actionMasked != MotionEvent.ACTION_MOVE) { speed?.recycle(); speed = null; swiped = null }
    }

    override fun onMeasure(width: Int, height: Int) {
        direction.last = startRtl
        super.onMeasure(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fun wide(i: Int) = doc.lines[i].isAtom || shown[i]?.look?.card == true
        if (w == oldw || shown.indices.none(::wide)) return
        for (i in shown.indices) if (wide(i)) { shown[i]?.let { for (span in it.spans + it.letters) text.removeSpan(span) }; shown[i] = null }
        respanned = true
        post { render() }
    }

    // ---- Taps on boxes, sections, links and pictures ----

    private var pressed: (() -> Unit)? = null
    private var pressedPicture: String? = null
    private var pressedLink: Mark? = null
    private var pressedCell: Cell? = null
    private var held = false
    private var penOn: String? = null
    private var downX = 0f
    private var downY = 0f

    /** What a tap here does, when it is not just placing the cursor. */
    private fun actionAt(x: Float, y: Float): (() -> Unit)? {
        val layout = layout ?: return null
        val inside = y - totalPaddingTop + scrollY
        if (inside < 0 || inside > layout.height) return null
        val row = layout.getLineForVertical(inside.toInt())
        val at = layout.getLineStart(row)
        if (at > doc.text.length) return null
        val i = doc.lineAt(at)
        val look = shown[i]?.look ?: return null
        val along = x - totalPaddingLeft
        val fromSide = (if (look.rtl) layoutWidth() - along else along) / dp
        val markerAt = look.indent - MARKER_WIDTH - 6..look.indent + 2
        when (look.marker) {
            is Marker.Check -> if (!readOnly && at == doc.startOf(i) && fromSide.toInt() in markerAt) return { performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); change { d, _, _ -> d.toggleTask(i) } }
            is Marker.Fold -> if (at == doc.startOf(i) && fromSide.toInt() in markerAt) return { change { d, _, _ -> d.setSectionOpen(i, !look.marker.open) } }
            else -> Unit
        }
        if (along < layout.getLineLeft(row) || along > layout.getLineRight(row)) return null
        if (look.table != null) {
            val (grid, left, top) = gridOn(i) ?: return null
            if (grid.reach > 0) swiped = grid
            val (r, c) = grid.cellAt(x - left, y + scrollY - top, movedBy(grid)) ?: return null
            if (readOnly) return {}
            val cell = Cell(look.table.id, r, c)
            pressedCell = cell
            return { onOpenCell(cell) }
        }
        if (look.picture != null) { pressedPicture = look.picture; return { onOpenPicture(look.picture) } }
        if (look.card) { val card = doc.cardOf(i) ?: return null; pressedLink = card
            val button = text.getSpans(card.start, card.end, CardSpan::class.java).firstOrNull()?.actionWidth ?: 0f
            val (left, right) = layout.getLineLeft(row) to layout.getLineRight(row)
            if (button > 0 && if (resources.getBoolean(R.bool.rtl)) along < left + button else along > right - button) return { onRestoreNote(card.noteId!!) }
            return { onOpenLink(card.href!!) } }
        // All of a name stands for one address, so where in it the finger is says nothing.
        val area = android.graphics.RectF()
        val selected = android.graphics.Path()
        for (m in doc.bareLinks) if (m != whole && layout.getLineForOffset(m.start) == row) {
            layout.getSelectionPath(m.start, m.end, selected)
            selected.computeBounds(area, true)
            if (area.contains(along, inside)) { pressedLink = m; return { onOpenLink(m.href!!) } }
        }
        val offset = layout.getOffsetForHorizontal(row, along)
        val link = (doc.marks + doc.addresses).firstOrNull { it.style == Style.LINK && it.start <= offset && it.end > offset } ?: return null
        if (link.noteId?.let(noteOf)?.state == LinkedNote.State.GONE) return null
        // Where the cursor is in a link, a long press selects a word of it as anywhere else.
        val (a, b) = selection()
        if (!isFocused || link.start > b || link.end < a) pressedLink = link
        return { onOpenLink(link.href!!) }
    }

    /** A picture, a link and a table have menus of their own. Android would select a word. */
    override fun performLongClick(): Boolean {
        val (picture, link) = pressedPicture to pressedLink
        val cell = pressedCell
        if (picture == null && link == null && cell == null) return super.performLongClick()
        pressed = null
        held = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        if (picture != null) onHoldPicture(picture) else if (cell != null) onHoldCell(cell) else onHoldLink(link!!)
        return true
    }

    private fun byPen(event: MotionEvent) = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS

    /**
     * A pen that moves over a text field writes letters in it, and Android takes such a touch away from the field.
     * It leaves only a disabled field alone: where `isAutoHandwritingEnabled` is off, it says that writing is not possible, and brings up the keyboard.
     */
    override fun isEnabled() = super.isEnabled() && !penOnPicture
    private var penOnPicture = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) penOnPicture = false
        if (held && event.actionMasked != MotionEvent.ACTION_DOWN) {
            swiped?.takeIf { speed != null }?.let { swipe(it, event) }
            // What is left of the touch would move the cursor and bring up the keyboard.
            if (event.actionMasked != MotionEvent.ACTION_UP) return true
            held = false
            val cancel = MotionEvent.obtain(event).apply { setAction(MotionEvent.ACTION_CANCEL) }
            super.onTouchEvent(cancel)
            cancel.recycle()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false; downX = event.x; downY = event.y
                glide.forceFinished(true)
                swiped = null; pressedCell = null; pressedPicture = null; pressedLink = null; pressed = actionAt(event.x, event.y)
                penOnPicture = (pressedPicture != null || pressedCell != null) && byPen(event)
                penOn = pressedPicture?.takeIf { byPen(event) && drawable(it) }
                if (penOn != null) parent?.requestDisallowInterceptTouchEvent(true) // the page would scroll
            }
            MotionEvent.ACTION_MOVE -> { val slop = ViewConfiguration.get(context).scaledTouchSlop; if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) {
                pressed = null
                if (swiped != null && abs(event.x - downX) > abs(event.y - downY)) {
                    held = true; cancelLongPress(); swipeX = event.x
                    speed = android.view.VelocityTracker.obtain()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                swiped = null
                penOn?.let { penOn = null; held = true; cancelLongPress(); onOpenPicture(it); return true }
            } }
            MotionEvent.ACTION_UP -> {
                val action = pressed
                pressed = null
                if (action != null && event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()) {
                    // The text field forgets the touch, so it does not bring up the keyboard.
                    val cancel = MotionEvent.obtain(event).apply { setAction(MotionEvent.ACTION_CANCEL) }
                    super.onTouchEvent(cancel)
                    cancel.recycle()
                    action()
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
        return super.onTouchEvent(event)
    }
}
