package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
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
    val onLink: () -> Unit,
    val onOpenLink: (String) -> Unit,
    /** The right mouse button, at a place in the window. */
    val onMenu: (IntOffset, Mark?) -> Unit,
    /** The cursor goes up from the first row. */
    val onLeaveTop: () -> Unit,
    /** Two clicks on a picture. */
    val onOpenPicture: (String) -> Unit,
)

/** The text of a note, to be written in. It takes the whole width, so that a press beside a line reaches the line. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoteBody(editing: Editing, focus: FocusRequester, scroll: ScrollState, viewport: Int, fills: Boolean, actions: BodyActions, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val colors = LocalColors.current
    val density = LocalDensity.current
    val letters = LocalLetters.current
    val (name, hint) = t("note_text") to t("write_here")
    val measurer = rememberTextMeasurer(0)
    val margin = marginOf(constraints.maxWidth, density)
    val width = maxOf(1, constraints.maxWidth - 2 * margin)
    val doc = editing.doc
    val before = remember { arrayOfNulls<Page>(1) }
    val page = remember(doc, width, colors, letters, density, actions.pictureOf) { Page.of(doc, width, colors, letters, density, measurer, actions.pictureOf, before[0]).also { before[0] = it } }
    val now by rememberUpdatedState(page)
    val act by rememberUpdatedState(actions)
    val keys = remember(editing) { Keys(editing) { now } }
    keys.actions = actions
    keys.viewport = viewport
    var focused by remember { mutableStateOf(false) }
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

    var over by remember { mutableStateOf(PointerIcon.Text) }
    val height = with(density) { maxOf(page.height, if (fills) viewport - top else 0f).toDp() }
    Canvas(
        Modifier.fillMaxWidth().height(height)
            .semantics { contentDescription = name }
            .onGloballyPositioned { placed[0] = it; top = it.positionInParent().y + (it.parentLayoutCoordinates?.positionInParent()?.y ?: 0f) }
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent(keys::onKey)
            .then(Typing(editing) { p -> now.cursorAt(p).translate(Offset(margin.toFloat(), 0f) + (placed[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero)) })
            .focusTarget() // not focusable(), which scrolls the title away to show the text
            .pointerHoverIcon(over)
            .pointerInput(editing, margin) {
                var clicks = 0
                var last = 0L
                var where = Offset.Zero
                var origin: IntRange? = null // what the first press of a drag took
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.first()
                        if (event.type == PointerEventType.Press && change.isConsumed) continue
                        val (x, y) = change.position - Offset(margin.toFloat(), 0f)
                        when (event.type) {
                            PointerEventType.Press -> {
                                focus.requestFocus()
                                keys.forgetColumn()
                                val spot = now.spotAt(x, y)
                                if (event.button == PointerButton.Secondary) {
                                    val at = (spot as? Spot.Letters)?.at
                                    if (spot is Spot.Atom) editing.selectAtom(spot.line) else if (at != null && at !in editing.start..editing.end) editing.select(at)
                                    val corner = placed[0]?.positionInRoot() ?: Offset.Zero
                                    act.onMenu(IntOffset((corner.x + margin + x).roundToInt(), (corner.y + y).roundToInt()), (spot as? Spot.Letters)?.link)
                                } else if (event.button == PointerButton.Primary || event.button == null) {
                                    clicks = if (change.uptimeMillis - last < 450 && (change.position - where).getDistance() < 6 * density.density) clicks % 3 + 1 else 1
                                    last = change.uptimeMillis; where = change.position
                                    origin = null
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
                                change.consume()
                            }
                            PointerEventType.Move, PointerEventType.Enter -> {
                                val from = origin
                                if (event.buttons.isPrimaryPressed && from != null) {
                                    if (abs(x - where.x) + abs(y - where.y) > 2 * density.density || editing.cursor != from.last) {
                                        val to = around(editing, now.offsetAt(x, y, seen = false), clicks)
                                        val (a, b) = if (to.first < from.first) from.last to to.first else from.first to maxOf(to.last, from.last)
                                        if (a != editing.anchor || b != editing.cursor) editing.select(a, b)
                                    }
                                    change.consume()
                                } else if (!event.buttons.isPrimaryPressed) over = when (val spot = now.spotAt(x, y)) {
                                    is Spot.Check, is Spot.Fold -> PointerIcon.Hand
                                    is Spot.Atom -> PointerIcon.Default
                                    is Spot.Letters -> if (spot.link != null && event.keyboardModifiers.isCtrlPressed) PointerIcon.Hand else PointerIcon.Text
                                }
                            }
                            PointerEventType.Release -> origin = null
                        }
                    }
                }
            },
    ) { inset(margin.toFloat(), 0f) {
        with(page) { draw(scroll.value - top - 200, scroll.value - top + viewport + 200, editing.start, editing.end, editing.composing) }
        if (doc == Doc() && !editing.readOnly) placeholder(this, hint, measurer, colors, letters, density)
        if (focused && lit && !editing.readOnly && editing.start == editing.end && editing.cursor <= page.doc.text.length) page.cursorAt(editing.cursor).let { drawRect(colors.accent, Offset(it.left - density.density, it.top), androidx.compose.ui.geometry.Size(2 * density.density, it.height)) }
    } }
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
        if (ctrl) when (key) {
            Key.A -> editing.selectAll()
            Key.C, Key.Insert -> actions.onCopy()
            Key.X -> { actions.onCopy(); if (editing.start != editing.end) editing.backspace() }
            Key.V -> actions.onPaste(shift)
            Key.Z -> if (shift) editing.redo() else editing.undo()
            Key.Y -> editing.redo()
            Key.B -> editing.toggle(Style.BOLD)
            Key.I -> editing.toggle(Style.ITALIC)
            Key.U -> editing.toggle(Style.UNDERLINE)
            Key.K -> actions.onLink()
            Key.MoveHome -> editing.moveTo(0, shift)
            Key.MoveEnd -> editing.moveTo(d.text.length, shift)
            Key.DirectionLeft, Key.DirectionRight -> editing.moveTo(if (onwards(key)) editing.nextWord(at) else editing.previousWord(at), shift)
            Key.Backspace -> editing.backspace(true)
            Key.Delete -> editing.delete(true)
            Key.Enter, Key.NumPadEnter -> { val line = d.lineAt(editing.start); if (d.lines[line].item?.checked != null) editing.changeInPlace { it.toggleTask(line) } }
            else -> return false
        } else when (key) {
            Key.Enter, Key.NumPadEnter -> if (shift) editing.lineBreak() else editing.enter()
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
