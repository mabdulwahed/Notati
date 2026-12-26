package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the text of a note asks of the page around it. */
class BodyActions(
    val pictureOf: (String) -> ImageBitmap?,
    val onPaste: (plain: Boolean) -> Unit,
    val onCopy: () -> Unit,
    /** What a shortcut asks that is not about the text itself: `Act.LINK`, a picture, a file or the name of a note. */
    val onAct: (Act) -> Unit,
    val onOpenLink: (String) -> Unit,
    /** The right mouse button, at a place in the window. */
    val onMenu: (IntOffset, Mark?) -> Unit,
    /** The cursor goes up from the first row. */
    val onLeaveTop: () -> Unit,
    /** Two clicks on a picture. */
    val onOpenPicture: (String) -> Unit,
    /** The links that are shown as cards or are to notes that are gone. */
    val links: Links = Links(),
    /** The card of a link: `at` is where the right button was pressed on it, and null for a click. */
    val onCard: (Mark, IntOffset?) -> Unit = { _, _ -> },
    /** The right button in a cell. */
    val onCellMenu: (IntOffset) -> Unit = {},
)

/** The text of a note, to be written in. It takes the whole width, so that a press beside a line reaches the line. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoteBody(editing: Editing, focus: FocusRequester, scroll: ScrollState, viewport: Int, fills: Boolean, actions: BodyActions, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    val letters = LocalLetters.current
    val (name, hint) = t("note_text") to t("write_here")
    val cellName = t("cell")
    val measurer = rememberTextMeasurer(0)
    val margin = marginOf(constraints.maxWidth, density)
    val width = maxOf(1, constraints.maxWidth - 2 * margin)
    val doc = editing.doc
    var focused by remember { mutableStateOf(false) }
    // An address is shown whole while the cursor is at it, so that it can be changed.
    val whole = if (focused && !editing.readOnly) doc.bareLinks.find { it.start <= editing.end && it.end >= editing.start } ?: doc.cardOf(doc.lineAt(editing.start)) else null
    val links = if (whole in actions.links.cards) actions.links.copy(cards = actions.links.cards - whole!!) else actions.links
    val slides = remember(editing) { Slides() }
    val before = remember { arrayOfNulls<Page>(1) }
    val page = remember(doc, width, colors, letters, density, actions.pictureOf, links) { Page.of(doc, width, colors, letters, density, measurer, actions.pictureOf, links, slides, before[0]).also { before[0] = it } }
    val icons = CARD_ICONS.associateWith { rememberVectorPainter(icon(it)) }
    val now by rememberUpdatedState(page)
    val act by rememberUpdatedState(actions)
    val keys = remember(editing) { Keys(editing) { now } }
    keys.actions = actions
    keys.viewport = viewport
    var top by remember { mutableFloatStateOf(0f) }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }

    var lit by remember { mutableStateOf(true) }
    LaunchedEffect(focused, editing.moves) { lit = true; while (focused) { delay(530); lit = !lit } }

    LaunchedEffect(editing.moves, page.height) {
        if (editing.moves == 0) return@LaunchedEffect
        withFrameNanos { } // the page has its new height by then
        val at = now.cursorAt(editing.cursor)
        val room = 28 * density.density
        val (from, to) = top + at.top - room to top + at.bottom + room
        if (at.top <= now.cursorAt(0).top) scroll.scrollTo(0) // with the title
        else if (from < scroll.value) scroll.scrollTo(from.roundToInt().coerceAtLeast(0))
        else if (to > scroll.value + viewport) scroll.scrollTo((to - viewport).roundToInt())
    }

    // ---- The cell that is written in ----
    val cells = editing.cells
    val open = cells.open
    val cellKeys = remember { FocusRequester() }
    val left = remember { booleanArrayOf(false) } // the keys had gone elsewhere when it was closed
    LaunchedEffect(open) {
        if (open != null) { left[0] = false; now.bring(open); runCatching { cellKeys.requestFocus() } }
        else if (cells.wasOpen && !left[0]) runCatching { focus.requestFocus() }
        cells.wasOpen = open != null
    }

    var over by remember { mutableStateOf(PointerIcon.Text) }
    val height = with(density) { maxOf(page.height, if (fills) viewport - top else 0f).toDp() }
    Box(Modifier.pointerInput(margin) { awaitPointerEventScope { while (true) {
        val event = awaitPointerEvent()
        if (event.type != PointerEventType.Scroll) continue
        val change = event.changes.first()
        val by = change.scrollDelta.let { if (it.x != 0f) it.x else if (event.keyboardModifiers.isShiftPressed) it.y else 0f }
        val grid = now.gridAt(change.position.x - margin, change.position.y)?.takeIf { it.reach > 0 && by != 0f } ?: continue
        slides.to(grid, slides.of(grid) + (if (letters.rtl) -by else by) * 48.dp.toPx())
        change.consume()
    } } }, AbsoluteAlignment.TopLeft) {
    Canvas(
        Modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = name }
            .onGloballyPositioned { placed[0] = it; top = generateSequence(it) { above -> above.parentLayoutCoordinates }.take(3).sumOf { above -> above.positionInParent().y.toDouble() }.toFloat() }
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused && cells.open != null) runCatching { cellKeys.requestFocus() } }
            .onKeyEvent(keys::onKey)
            .then(Typing(editing) { p -> now.cursorAt(p).translate(Offset(margin.toFloat(), 0f) + (placed[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero)) })
            .focusTarget() // not focusable(), which scrolls the title away to show the text
            .pointerHoverIcon(over)
            .pointerInput(editing, margin) {
                var clicks = 0
                var last = 0L
                var where = Offset.Zero
                var origin: IntRange? = null // what the first press of a drag took
                var bar: Triple<Grid, Float, Float>? = null // the bar of a table that is held, where the table was and the mouse
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        if (event.type == PointerEventType.Press && change.isConsumed) continue
                        val (x, y) = change.position - Offset(margin.toFloat(), 0f)
                        when (event.type) {
                            PointerEventType.Press -> {
                                val spot = now.spotAt(x, y)
                                val at = (placed[0]?.positionInRoot() ?: Offset.Zero).let { IntOffset((it.x + margin + x).roundToInt(), (it.y + y).roundToInt()) }
                                origin = null
                                change.consume()
                                if (spot is Spot.Card) { clicks = 0; act.onCard(spot.link, at.takeIf { event.button == PointerButton.Secondary }); continue }
                                if (spot is Spot.Bar) { bar = Triple(spot.grid, slides.of(spot.grid), x); continue }
                                if (spot is Spot.InCell && !editing.readOnly) {
                                    val second = event.button == PointerButton.Secondary
                                    if (!second || cells.open != spot.cell) cells.open(spot.cell, spot.place)
                                    clicks = 0
                                    if (second) act.onCellMenu(at)
                                    continue
                                }
                                cells.close()
                                focus.requestFocus()
                                keys.forgetColumn()
                                if (event.button == PointerButton.Secondary) {
                                    val place = (spot as? Spot.Letters)?.at
                                    if (spot is Spot.Atom) editing.selectAtom(spot.line) else if (place != null && place !in editing.start..editing.end) editing.select(place)
                                    act.onMenu(at, (spot as? Spot.Letters)?.link)
                                } else if (event.button == PointerButton.Primary || event.button == null) {
                                    clicks = if (change.uptimeMillis - last < 450 && (change.position - where).getDistance() < 6 * density.density) clicks % 3 + 1 else 1
                                    last = change.uptimeMillis; where = change.position
                                    when {
                                        spot is Spot.Check -> { clicks = 0; editing.changeInPlace { it.toggleTask(spot.line) } }
                                        spot is Spot.Fold -> { clicks = 0; editing.changeInPlace { d -> d.setSectionOpen(spot.line, !d.sectionOf(spot.line)!!.open) } }
                                        spot is Spot.Atom -> { editing.selectAtom(spot.line); if (clicks == 2) editing.doc.lines[spot.line].attachment?.let { clicks = 0; act.onOpenPicture(it) } }
                                        spot is Spot.Letters && spot.link != null && event.keyboardModifiers.isCtrlPressed -> { clicks = 0; act.onOpenLink(spot.link.href!!) }
                                        spot is Spot.Letters -> {
                                            if (event.keyboardModifiers.isShiftPressed) { editing.moveTo(spot.at, true); origin = editing.anchor..editing.anchor }
                                            else {
                                                val taken = around(editing, spot.at, clicks)
                                                editing.select(taken.first, taken.last)
                                                origin = taken
                                            }
                                        }
                                    }
                                }
                            }
                            PointerEventType.Move, PointerEventType.Enter -> {
                                val from = origin
                                val held = bar
                                if (held != null) { slides.to(held.first, held.second + held.first.slid(x - held.third)); change.consume(); continue }
                                if (event.buttons.isPrimaryPressed && from != null) {
                                    if (abs(x - where.x) + abs(y - where.y) > 2 * density.density || editing.cursor != from.last) {
                                        val to = around(editing, now.offsetAt(x, y, seen = false), clicks)
                                        val (a, b) = if (to.first < from.first) from.last to to.first else from.first to maxOf(to.last, from.last)
                                        if (a != editing.anchor || b != editing.cursor) editing.select(a, b)
                                    }
                                    change.consume()
                                } else if (!event.buttons.isPrimaryPressed) over = when (val spot = now.spotAt(x, y)) {
                                    is Spot.Check, is Spot.Fold, is Spot.Card, is Spot.Bar -> PointerIcon.Hand
                                    is Spot.InCell -> if (editing.readOnly) PointerIcon.Default else PointerIcon.Text
                                    is Spot.Atom -> PointerIcon.Default
                                    is Spot.Letters -> if (spot.link != null && event.keyboardModifiers.isCtrlPressed) PointerIcon.Hand else PointerIcon.Text
                                }
                            }
                            PointerEventType.Release -> { origin = null; bar = null }
                        }
                    }
                }
            },
    ) { inset(margin.toFloat(), 0f) {
        with(page) { draw(scroll.value - top - 200, scroll.value - top + viewport + 200, editing.start, editing.end, editing.composing, open, icons) }
        if (doc == Doc() && !editing.readOnly) placeholder(this, hint, measurer, colors, letters, density)
        if (focused && lit && !editing.readOnly && editing.start == editing.end && editing.cursor <= page.doc.text.length) page.cursorAt(editing.cursor).let { drawRect(colors.accent, Offset(it.left - density.density, it.top), androidx.compose.ui.geometry.Size(2 * density.density, it.height)) }
    } }
    if (open != null) page.placeOf(open)?.let { (table, words) ->
        fun px(v: Float) = with(density) { v.toDp() }
        val text = cells.field.text
        val rtl = text.firstNotNullOfOrNull(::isRtl) ?: letters.rtl
        val head = cells.table!!.header && open.row == 0
        val rows = remember { arrayOfNulls<TextLayoutResult>(1) }
        val had = remember { booleanArrayOf(false) }
        Box(Modifier.absoluteOffset(px(margin + table.left), px(table.top)).size(px(table.width), px(table.height)).clipToBounds(), AbsoluteAlignment.TopLeft) {
            BasicTextField(
                cells.field, cells::write,
                Modifier.absoluteOffset(px(words.left), px(words.top)).width(px(words.width)).semantics { contentDescription = cellName }.focusRequester(cellKeys)
                    // Pressed outside the note, as on its title, it is closed and the keys stay there.
                    .onFocusChanged { if (had[0] && !it.isFocused && cells.open != null) { left[0] = true; cells.close() }; had[0] = it.isFocused }
                    .onPreviewKeyEvent { onCellKey(editing, it, rows[0], rtl, act) }
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press || event.button != PointerButton.Secondary) continue
                        val corner = placed[0]?.positionInRoot() ?: Offset.Zero
                        val change = event.changes.first().also { it.consume() }
                        val at = now.placeOf(cells.open ?: continue) ?: continue
                        act.onCellMenu(IntOffset((corner.x + margin + at.first.left + at.second.left + change.position.x).roundToInt(), (corner.y + at.first.top + at.second.top + change.position.y).roundToInt()))
                    } } },
                textStyle = Page.cellStyle(rtl, head, colors, letters), cursorBrush = SolidColor(colors.accent), onTextLayout = { rows[0] = it },
                visualTransformation = { TransformedText(letters.paired(it.text), OffsetMapping.Identity) },
            )
        }
    }
    }
}

private val CARD_ICONS = listOf("globe", "notebook_text", "lock", "trash_2")

/** What the keys do in a cell, beside writing. */
private fun onCellKey(editing: Editing, event: KeyEvent, rows: TextLayoutResult?, rtl: Boolean, actions: BodyActions): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isAltPressed) return false
    val cells = editing.cells
    val at = cells.field.selection
    val (shift, end) = event.isShiftPressed to cells.field.text.length
    if (event.isCtrlPressed) when (event.key) {
        Key.Z -> if (shift) editing.redo() else editing.undo()
        Key.Y -> editing.redo()
        Key.C, Key.Insert -> actions.onCopy()
        Key.X -> { actions.onCopy(); if (!at.collapsed) cells.put("") }
        Key.V -> actions.onPaste(true)
        else -> return false
    } else when (event.key) {
        Key.Escape -> cells.leave(true)
        Key.Tab -> cells.step(if (shift) -1 else 1, grow = !shift)
        Key.Enter, Key.NumPadEnter -> if (shift) cells.put("\n") else cells.stepRow(1, grow = true)
        Key.DirectionUp, Key.DirectionDown -> {
            if (shift || rows == null) return false
            val row = rows.getLineForOffset(at.end.coerceAtMost(rows.layoutInput.text.length))
            if (event.key == Key.DirectionUp && row == 0) cells.stepRow(-1) else if (event.key == Key.DirectionDown && row == rows.lineCount - 1) cells.stepRow(1) else return false
        }
        Key.DirectionLeft, Key.DirectionRight -> {
            val on = rtl == (event.key == Key.DirectionLeft)
            if (shift || !at.collapsed || at.end != if (on) end else 0) return false
            cells.step(if (on) 1 else -1)
        }
        else -> return false
    }
    return true
}

/** The room beside the text on each side: it is never wider than 720 dp. */
fun marginOf(width: Int, density: Density) = with(density) { maxOf(32.dp.roundToPx(), (width - 720.dp.roundToPx()) / 2) }

private fun placeholder(scope: androidx.compose.ui.graphics.drawscope.DrawScope, hint: String, measurer: androidx.compose.ui.text.TextMeasurer, colors: Colors, letters: Letters, density: Density) {
    val text = measurer.measure(letters.paired(hint), androidx.compose.ui.text.TextStyle(colors.muted, 17.sp, fontFamily = letters.latin), density = density)
    with(scope) { translate(if (letters.rtl) size.width - text.size.width - 6 * density.density else 6 * density.density, 0f) { drawText(text) } }
}

/** What one, two or three clicks select: a place, a word or a line. */
private fun around(editing: Editing, at: Int, clicks: Int): IntRange = when (clicks) {
    2 -> editing.wordAt(at)
    3 -> editing.doc.lineAt(at).let { editing.doc.startOf(it)..editing.doc.endOf(it) }
    else -> at..at
}

/** What the keys do. */
class Keys(private val editing: Editing, private val page: () -> Page) {
    lateinit var actions: BodyActions
    var viewport = 0
    /** Going up and down stays in the column where it started. */
    private var column: Float? = null
    fun forgetColumn() { column = null }
    /** The first half of an emoji. It comes as two letters. */
    private var half: Char? = null

    fun onKey(event: KeyEvent): Boolean {
        val typed = event.awtEventOrNull
        if (typed?.id == java.awt.event.KeyEvent.KEY_TYPED) {
            val c = typed.keyChar
            // With AltGr, Windows says that Ctrl and Alt are pressed too.
            if (c.isISOControl() || c == java.awt.event.KeyEvent.CHAR_UNDEFINED || typed.isControlDown != typed.isAltDown && !typed.isAltGraphDown) return false
            if (c.isHighSurrogate()) { half = c; return true }
            editing.type((half?.takeIf { c.isLowSurrogate() }?.toString() ?: "") + c)
            half = null; column = null
            return true
        }
        if (event.type != KeyEventType.KeyDown) return false
        val (ctrl, shift) = event.isCtrlPressed to event.isShiftPressed
        if (event.isAltPressed) return false
        val key = event.key
        if (key != Key.DirectionUp && key != Key.DirectionDown && key != Key.PageUp && key != Key.PageDown) if (key != Key.ShiftLeft && key != Key.ShiftRight) column = null
        val (d, at) = editing.doc to editing.cursor
        if (ctrl) Act.of(key, true, shift, inText = true)?.let { if (!editing.readOnly && !editing.act(it)) actions.onAct(it); return true }
        if (ctrl) when (key) {
            Key.A -> editing.selectAll()
            Key.C, Key.Insert -> actions.onCopy()
            Key.X -> { actions.onCopy(); if (editing.start != editing.end) editing.backspace() }
            Key.V -> actions.onPaste(shift)
            Key.Z -> editing.redo()
            Key.MoveHome -> editing.moveTo(0, shift)
            Key.MoveEnd -> editing.moveTo(d.text.length, shift)
            Key.DirectionLeft, Key.DirectionRight -> editing.moveTo(if (onwards(key)) editing.nextWord(at) else editing.previousWord(at), shift)
            Key.Backspace -> editing.backspace(true)
            Key.Delete -> editing.delete(true)
            Key.Enter, Key.NumPadEnter -> { val line = d.lineAt(editing.start); if (d.lines[line].item?.checked != null) editing.changeInPlace { it.toggleTask(line) } }
            else -> return false
        } else when (key) {
            Key.Enter, Key.NumPadEnter -> {
                val table = editing.atom?.let { d.lines[it].table }
                if (table != null) editing.cells.open(Cell(table.id, 0, 0)) else if (shift) editing.lineBreak() else editing.enter()
            }
            Key.Backspace -> editing.backspace()
            Key.Delete -> if (shift) { actions.onCopy(); if (editing.start != editing.end) editing.backspace() } else editing.delete()
            Key.Insert -> if (shift) actions.onPaste(false) else return false
            Key.Tab -> if (!editing.indent(shift) && !shift && d.lines[d.lineAt(at)].kind == Kind.CODE) editing.type("\t")
            Key.DirectionLeft, Key.DirectionRight -> {
                val on = onwards(key)
                // With something selected, an arrow goes to that end of it.
                if (!shift && editing.start != editing.end) editing.select(if (on) editing.end else editing.start)
                else editing.moveTo(if (on) editing.next(at) else editing.previous(at), shift)
            }
            Key.DirectionUp, Key.DirectionDown -> {
                val x = column ?: page().cursorAt(at).left
                val to = page().step(at, if (key == Key.DirectionUp) -1 else 1, x)
                // A table on the way is gone into, not over.
                val table = to?.let(d::lineAt)?.takeIf { !shift && !editing.readOnly && it != d.lineAt(at) }?.let { d.lines[it].table }
                if (table != null) { editing.cells.open(Cell(table.id, if (key == Key.DirectionDown) 0 else table.rows.lastIndex, 0)); return true }
                if (to == null && key == Key.DirectionUp && !shift) actions.onLeaveTop()
                else editing.moveTo(to ?: if (key == Key.DirectionUp) 0 else d.text.length, shift)
                column = x
            }
            Key.PageUp, Key.PageDown -> {
                val here = page().cursorAt(at)
                val x = column ?: here.left
                val y = here.center.y + (if (key == Key.PageUp) -1 else 1) * viewport * .85f
                editing.moveTo(page().offsetAt(x, y.coerceIn(0f, page().height)), shift)
                column = x
            }
            Key.MoveHome -> editing.moveTo(page().rowEnd(at, false), shift)
            Key.MoveEnd -> editing.moveTo(page().rowEnd(at, true), shift)
            Key.Escape -> if (editing.start != editing.end) editing.select(editing.cursor) else return false
            else -> return false
        }
        return true
    }

    /** In an Arabic line the left arrow goes on, in an English one the right. */
    private fun onwards(key: Key) = page().isRtl(editing.cursor) == (key == Key.DirectionLeft)
}

// ---- Input methods: the emoji panel, writing by voice, and languages that need more than one key for a letter ----

private data class Typing(val editing: Editing, val placeOf: (Int) -> Rect) : ModifierNodeElement<TypingNode>() {
    override fun create() = TypingNode(editing, placeOf)
    override fun update(node: TypingNode) { node.editing = editing; node.placeOf = placeOf }
}

@OptIn(ExperimentalComposeUiApi::class)
private class TypingNode(var editing: Editing, var placeOf: (Int) -> Rect) : Modifier.Node(), PlatformTextInputModifierNode, FocusEventModifierNode {
    private var session: Job? = null

    override fun onFocusEvent(focusState: FocusState) {
        if (!focusState.isFocused) { session?.cancel(); session = null; editing.endComposing() }
        else if (session == null) session = coroutineScope.launch { establishTextInputSession { startInputMethod(Request()) } }
    }

    private inner class Request : PlatformTextInputMethodRequest {
        private val range get() = TextRange(editing.start, editing.end)
        private val composition get() = editing.composing?.let { TextRange(it.first, it.last) }
        override val value = { TextFieldValue(editing.doc.text, range, composition) }
        override val state: TextEditorState = object : TextEditorState {
            override val text get() = editing.doc.text
            override val length get() = text.length
            override fun get(index: Int) = text[index]
            override fun subSequence(startIndex: Int, endIndex: Int) = text.subSequence(startIndex, endIndex)
            override fun toString() = text
            override val selection get() = range
            override val composition get() = this@Request.composition
        }
        override val imeOptions = ImeOptions.Default
        override val onEditCommand: (List<EditCommand>) -> Unit = { all -> for (c in all) when (c) {
            is CommitTextCommand -> editing.type(c.text)
            is SetComposingTextCommand -> editing.compose(c.text)
            is FinishComposingTextCommand -> editing.endComposing()
            is DeleteSurroundingTextInCodePointsCommand -> remove(c.lengthBeforeCursor)
            is BackspaceCommand -> editing.backspace()
        } }
        override val onImeAction: ((ImeAction) -> Unit)? = null
        override val textLayoutResult: () -> TextLayoutResult? = { null }
        override val focusedRectInRoot = { placeOf(editing.cursor) }
        override val textFieldRectInRoot = { placeOf(editing.cursor) }
        override val textClippingRectInRoot = { placeOf(editing.cursor) }
        override val unclippedTextOffsetInRoot = { placeOf(0).topLeft }
        override val editText: (TextEditingScope.() -> Unit) -> Unit = { work -> scope.work() }
        private val scope = object : TextEditingScope {
            override fun deleteSurroundingTextInCodePoints(lengthBeforeCursor: Int, lengthAfterCursor: Int) = remove(lengthBeforeCursor)
            override fun commitText(text: CharSequence, newCursorPosition: Int) = editing.type(text.toString())
            override fun setComposingText(text: CharSequence, newCursorPosition: Int) = editing.compose(text.toString())
            override fun finishComposingText() = editing.endComposing()
            override fun setComposingRegion(start: Int, end: Int) = Unit
            override fun setSelection(start: Int, end: Int) = editing.select(start, end)
        }
        private fun remove(before: Int) = repeat(before) { editing.backspace() }
    }
}
