package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.mentionsOf
import io.github.mabdulwahed.notati.text.*
import java.io.File

/** The name of what a button does, with its keys. */
@Composable
private fun t(act: Act) = t(act.label) + " (${act.keys})"

private enum class Panel { HEADING, FORMAT, LINK }

/** The open note, to be read and written in. */
@Composable
fun NotePage(desk: Desk, open: Open, modifier: Modifier) {
    val note = desk.current(open.id) ?: return
    val c = LocalColors.current
    val letters = LocalLetters.current
    val editing = open.editing
    var panel by remember(open) { mutableStateOf<Panel?>(null) }
    fun add(files: List<File>) { panel = null; open.add(files); desk.keysTo(Zone.TEXT) }
    fun insert(act: Act) { when (act) {
        Act.PICTURE -> add(desk.picker.pictures())
        Act.FILE -> add(desk.picker.files())
        Act.LINK -> panel = Panel.LINK
        Act.LINK_NOTE -> { panel = null; desk.askNote(open.id) { editing.linkTo(it.id, desk.names.of(it), null) } }
        else -> editing.act(act)
    } }

    var over by remember(open) { mutableStateOf(false) }
    Box(modifier.fillMaxHeight().background(c.note(note.color, page = true)).dropped(!note.trashed, { over = it }) { files, picture -> if (picture != null) open.addPictures(listOf(picture)) else add(files) }) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(14.dp, 9.dp), Arrangement.spacedBy(4.dp), Alignment.Top) {
                if (desk.grid && desk.search == null) Tool("x", t("close_note"), tint = c.accent) { desk.close(); desk.keysTo(Zone.LIST) }
                if (note.trashed) Words(t("in_trash_hint"), Modifier.weight(1f).padding(8.dp), c.muted, 14, lines = 2)
                else Box(Modifier.weight(1f)) {
                    // A cell holds plain words, so its tools take the place of those for the text, with the room that these had.
                    val writing = editing.cells.open != null
                    Box(if (writing) Modifier.alpha(0f).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }.clearAndSetSemantics { } else Modifier) {
                        Toolbar(editing, panel, { panel = if (panel == it) null else it }, { at -> panel = null; desk.menuUnder(at, listOf("image" to Act.PICTURE, "paperclip" to Act.FILE, "table" to Act.TABLE, "link" to Act.LINK, "notebook_text" to Act.LINK_NOTE).map { (icon, act) -> Choice(icon, desk.words.say(act.label), act.keys, on = act == Act.LINK && editing.state.link != null) { insert(act) } }) })
                    }
                    if (writing) TableTools(editing)
                }
                NoteTools(desk, note)
            }
            Divider()
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val scroll = remember(open) { ScrollState(0) }
                val viewport = constraints.maxHeight
                val room = constraints.maxWidth
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = with(LocalDensity.current) { marginOf(room, this).toDp() })) {
                        val words = remember(editing.doc) { editing.doc.words.replace(ATOM, ' ').split(Regex("\\s+")).count { it.isNotEmpty() } }
                        val count = remember(editing.doc) { editing.doc.words.count { it != '\n' && it != '\t' && it != ATOM } }
                        FlowRow(Modifier.padding(top = 16.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
                            Row((if (note.trashed || desk.store.note(note.id) == null) Modifier else Modifier.hovered(RoundedCornerShape(7.dp)).press(t("versions")) { desk.askVersions(note) }).padding(vertical = 2.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph("history", c.accent, 16.dp); Words(t("last_edit", LocalTongue.current.date(note.updatedAt, false)), color = c.muted, size = 14) }
                            Words(t("counts", words, count), color = c.muted, size = 14)
                        }
                        val hint = t("title")
                        BasicTextField(
                            open.title, { open.title = it.copy(it.text.replace("\n", " ")) },
                            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp).focusRequester(desk.titleKeys).onFocusChanged { if (it.isFocused) desk.zone = Zone.TITLE }.onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.DirectionDown || it.key == Key.Tab && !it.isShiftPressed)) { if (it.key != Key.DirectionDown) editing.select(0); desk.keysTo(Zone.TEXT); true } else false
                            },
                            readOnly = note.trashed,
                            textStyle = TextStyle(c.text, (24 * letters.scale(open.title.text)).sp, FontWeight.Bold, fontFamily = letters.latin, lineHeight = 1.55.em, textAlign = if (open.title.text.firstNotNullOfOrNull(::isRtl) ?: letters.rtl) TextAlign.Right else TextAlign.Left, textDirection = if (letters.rtl) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr),
                            cursorBrush = SolidColor(c.accent),
                            visualTransformation = { TransformedText(letters.paired(it.text), OffsetMapping.Identity) },
                            decorationBox = { field -> Box(propagateMinConstraints = true) { if (open.title.text.isEmpty()) Words(hint, color = c.muted, size = 24, weight = FontWeight.Bold); field() } },
                        )
                        Labels(desk, note)
                    }
                    val pictureOf = remember(open, open.pictures, desk.store.fetched) { { id: String -> open.pictureOf(id) } }
                    val mentions = remember(desk.store.notes, desk.hidden, open.id) { mentionsOf(open.id, desk.visible, desk::named) }
                    // The files come right after the words. Without any, a press anywhere under the words reaches the text.
                    NoteBody(editing, desk.textKeys, scroll, viewport, open.filesOf(note).isEmpty() && open.adding == 0 && mentions.isEmpty(), BodyActions(
                        pictureOf, open::paste, open::copy, { if (!note.trashed) insert(it) }, desk::goTo, { at, link -> panel = null; desk.menu = Menu(at, textChoices(desk, open, link) { panel = Panel.LINK }) },
                        { open.title = open.title.copy(selection = TextRange(open.title.text.length)); desk.keysTo(Zone.TITLE) },
                        { id -> note.attachments.find { it.id == id }?.let { desk.openFile(note.id, it) } },
                        linksIn(desk, editing.doc),
                        { link, at -> if (at == null) desk.goTo(link.href!!) else { panel = null; desk.menu = Menu(at, desk.linkChoices(open, link) { panel = Panel.LINK }) } },
                        { at -> desk.menu = Menu(at, tableChoices(desk, open, c.red)) },
                    ), Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) desk.zone = Zone.TEXT })
                    val beside = Modifier.padding(horizontal = with(LocalDensity.current) { marginOf(room, this).toDp() })
                    FilesBelow(desk, open, note, beside)
                    Mentions(desk, mentions, beside)
                }
                CompositionLocalProvider(LocalScrollbarStyle provides bars()) { VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(3.dp)) }
            }
        }
        if (over) Box(Modifier.fillMaxSize().padding(8.dp).background(c.soft.copy(alpha = .92f), RoundedCornerShape(16.dp)).border(2.dp, c.fill, RoundedCornerShape(16.dp)), Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { Glyph("paperclip", c.accent, 34.dp); Words(t("drop_here"), size = 17, weight = FontWeight.SemiBold) }
        }
        if (panel == Panel.LINK) LinkPanel(editing) { panel = null; desk.keysTo(Zone.TEXT) }
    }
}

/** What is done to the note as a whole. */
@Composable
private fun NoteTools(desk: Desk, note: Note) = Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    val c = LocalColors.current
    if (note.trashed) {
        Tool("rotate_ccw", t("restore"), tint = c.accent) { desk.restore(listOf(note)) }
        Tool("trash_2", t("delete_forever"), tint = c.red) { desk.askForever(listOf(note)) }
    } else {
        Tool(if (note.pinned) "pin_filled" else "pin", t(if (note.pinned) "unpin" else "pin") + " (${Act.PIN.keys})", tint = c.accent) { desk.pin(listOf(note), !note.pinned) }
        Under { at -> Tool("circle_ellipsis", t("note_menu"), tint = c.accent) { desk.menuUnder(at(), desk.noteChoices(listOf(note), c.red, inList = false)) } }
    }
}

@Composable
private fun Labels(desk: Desk, note: Note) {
    val c = LocalColors.current
    val labels = desk.store.labels.filter { it.id in note.labels }
    if (note.trashed && labels.isEmpty()) return
    FlowRow(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(6.dp)) {
        for (l in labels) Chip("tag", l.name, c.labelText(l.color), labelColor(l.color).copy(alpha = .16f), if (note.trashed) Modifier else Modifier.press(l.name) { desk.askLabels(listOf(note)) })
        if (!note.trashed) Chip("plus", t("a_label"), c.text, c.code, Modifier.press(t("add_label")) { desk.askLabels(listOf(note)) })
    }
}

/** In the order of use: going back, how the words look, lists, and what is put in. */
@Composable
private fun Toolbar(editing: Editing, panel: Panel?, show: (Panel) -> Unit, onInsert: (IntOffset) -> Unit) {
    val s = editing.state
    @Composable
    fun tool(icon: String, act: Act, on: Boolean, enabled: Boolean = true) = Tool(icon, t(act), on, enabled) { editing.act(act) }
    @Composable
    fun styled(icon: String, style: Style, act: Act) = tool(icon, act, style in s.styles)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(1.dp), Arrangement.spacedBy(4.dp)) {
        tool("undo_2", Act.UNDO, false, s.canUndo)
        tool("redo_2", Act.REDO, false, s.canRedo)
        Line()
        Box(Modifier.padding(end = 3.dp)) {
            NamedTool(null, t(if (s.heading == 1) "heading_large" else if (s.heading > 1) "heading_small" else "plain"), t("heading"), panel == Panel.HEADING) { show(Panel.HEADING) }
            if (panel == Panel.HEADING) Below({ show(Panel.HEADING) }) { Card(Modifier.width(220.dp)) {
                for ((level, act) in listOf(1 to Act.LARGE, 2 to Act.SMALL, 0 to Act.PLAIN)) MenuRow(null, t(act.label), act.keys, on = s.heading == level || level == 2 && s.heading > 2, weight = if (level > 0) FontWeight.SemiBold else FontWeight.Normal) {
                    editing.change { d, a, b -> d.setHeading(level, a, b) }; show(Panel.HEADING)
                }
            } }
        }
        styled("bold", Style.BOLD, Act.BOLD)
        styled("italic", Style.ITALIC, Act.ITALIC)
        styled("underline", Style.UNDERLINE, Act.UNDERLINE)
        styled("highlighter", Style.HIGHLIGHT, Act.HIGHLIGHT)
        Box {
            Tool("type", t("more_formats"), panel == Panel.FORMAT) { show(Panel.FORMAT) }
            if (panel == Panel.FORMAT) Below({ show(Panel.FORMAT) }) { Card {
                Row {
                    styled("strikethrough", Style.STRIKE, Act.STRIKE)
                    tool("quote", Act.QUOTE, s.quote)
                    Tool("list_collapse", t("section"), s.section) { editing.edit { d, a, b -> if (s.section) Edited(d.unsetSection(d.lineAt(a)), a, b) else d.addSection(a, b) } }
                    Tool("code", t("code"), s.code) { editing.change { d, a, b -> d.toggleCode(a, b) } }
                }
                Row {
                    for (to in if (LocalLetters.current.rtl) listOf("right", "center", "left") else listOf("left", "center", "right")) Tool("align_$to", t("align_$to"), s.align == to) { editing.change { d, a, b -> d.setAlign(to, a, b) } }
                    tool("remove_formatting", Act.CLEAR, false)
                }
            } }
        }
        Line()
        tool("list_checks", Act.TASKS, s.list == ListKind.TASKS)
        tool("list", Act.BULLETS, s.list == ListKind.BULLETS)
        tool("list_ordered", Act.NUMBERS, s.list == ListKind.NUMBERS)
        Line()
        Under { at -> NamedTool("plus", t("insert"), t("insert"), false) { onInsert(at()) } }
    }
}

@Composable
private fun Line() = Box(Modifier.padding(4.dp, 6.dp).size(1.dp, 24.dp).background(LocalColors.current.line))

/** A button with words, for one that opens a list. */
@Composable
private fun NamedTool(icon: String?, text: String, name: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    Row(Modifier.hovered(RoundedCornerShape(9.dp), if (on) c.soft else c.code).press(name, onClick = remember { { now() } }).heightIn(min = 36.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, size = 18.dp)
        Words(text, size = 14)
        Glyph("chevron_down", c.muted, 15.dp)
    }
}

/** What is done to the table that is written in. */
@Composable
private fun TableTools(editing: Editing) {
    val c = LocalColors.current
    val cells = editing.cells
    val (at, table) = (cells.open ?: return) to (cells.table ?: return)
    val s = editing.state
    @Composable
    fun named(icon: String, text: String, name: String, onClick: () -> Unit) { val now by rememberUpdatedState(onClick); Row(Modifier.hovered(RoundedCornerShape(9.dp)).press(name, onClick = remember { { now() } }).height(36.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Glyph(icon, c.accent); Words(text, size = 14) } }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
        named("plus", t("a_row"), t("row_below")) { cells.addRow(at.row + 1) }
        named("plus", t("a_column"), t("column_after")) { cells.addColumn(at.column + 1) }
        Line()
        Tool("between_horizontal_start", t("row_above")) { cells.addRow(at.row) }
        Tool("between_vertical_start", t("column_before")) { cells.addColumn(at.column) }
        Tool("panel_top", t("first_row_heads"), table.header) { cells.setHeader(!table.header) }
        Tool("rows_2", t("row_delete"), enabled = table.rows.size > 1, tint = c.red) { cells.removeRow() }
        Tool("columns_2", t("column_delete"), enabled = table.columns > 1, tint = c.red) { cells.removeColumn() }
        Tool("trash_2", t("table_delete"), tint = c.red) { cells.removeTable() }
        Line()
        Tool("undo_2", t(Act.UNDO), enabled = s.canUndo) { editing.undo() }
        Tool("redo_2", t(Act.REDO), enabled = s.canRedo) { editing.redo() }
        Tool("check", t("table_leave") + " (Esc)", tint = c.accent) { cells.leave(true) }
    }
}

/** What the right button offers in a cell. */
private fun tableChoices(desk: Desk, open: Open, red: androidx.compose.ui.graphics.Color): List<Choice?> {
    val (words, cells) = desk.words to open.editing.cells
    val (at, table) = (cells.open ?: return emptyList()) to (cells.table ?: return emptyList())
    val some = cells.selected.isNotEmpty()
    return listOf(
        Choice("scissors", words.say("cut"), "Ctrl+X", enabled = some) { open.copy(); cells.put("") }, Choice("copy", words.say("copy"), "Ctrl+C", enabled = some) { open.copy() }, Choice("clipboard_paste", words.say("paste"), "Ctrl+V") { open.paste(true) }, null,
        Choice("plus", words.say("row_below")) { cells.addRow(at.row + 1) }, Choice("between_horizontal_start", words.say("row_above")) { cells.addRow(at.row) },
        Choice("plus", words.say("column_after")) { cells.addColumn(at.column + 1) }, Choice("between_vertical_start", words.say("column_before")) { cells.addColumn(at.column) },
        Choice("panel_top", words.say("first_row_heads"), on = table.header) { cells.setHeader(!table.header) }, null,
        Choice("rows_2", words.say("row_delete"), enabled = table.rows.size > 1, tint = red) { cells.removeRow() }, Choice("columns_2", words.say("column_delete"), enabled = table.columns > 1, tint = red) { cells.removeColumn() },
        Choice("trash_2", words.say("table_delete"), tint = red) { cells.removeTable() },
    )
}

/** Under a button. The keys stay with the text. */
@Composable
private fun Below(onClose: () -> Unit, content: @Composable () -> Unit) {
    val place = remember { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            IntOffset((anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), anchorBounds.bottom)
    } }
    Popup(place, onClose, PopupProperties(focusable = false), content = content)
}

/** What the right button offers in the text. */
private fun textChoices(desk: Desk, open: Open, link: Mark?, onLink: () -> Unit): List<Choice?> {
    val editing = open.editing
    val some = editing.start != editing.end
    val words = desk.words
    val writes = !editing.readOnly
    val picture = editing.atom?.let { editing.doc.lines[it].attachment }?.let { id -> desk.current(open.id)?.attachments?.find { it.id == id } }
    return link?.let { desk.linkChoices(open, it, onLink) + null }.orEmpty() + listOfNotNull(
        picture?.let { Choice("image", words.say("open_picture"), words.say("double_click")) { desk.openFile(open.id, it) } },
        picture?.let { Choice("save", words.say("save_as")) { desk.saveFile(it) } },
        if (writes) Choice("scissors", words.say("cut"), "Ctrl+X", enabled = some) { open.copy(); editing.backspace() } else null,
        Choice("copy", words.say("copy"), "Ctrl+C", enabled = some) { open.copy() },
        if (writes) Choice("clipboard_paste", words.say("paste"), "Ctrl+V") { open.paste(false) } else null,
        if (writes) Choice("file_text", words.say("paste_text"), "Ctrl+Shift+V") { open.paste(true) } else null,
        Choice("text_select", words.say("select_all"), "Ctrl+A") { editing.selectAll() },
    )
}

@Composable
private fun LinkPanel(editing: Editing, onClose: () -> Unit) {
    val c = LocalColors.current
    val here = remember { editing.state.link }
    var typed by remember { mutableStateOf(TextFieldValue(here.orEmpty(), TextRange(0, here.orEmpty().length))) }
    val focus = remember { FocusRequester() }
    fun done(address: String) { if (address != here.orEmpty()) editing.link(address); onClose() }
    Popup(Alignment.TopCenter, with(LocalDensity.current) { IntOffset(0, 60.dp.roundToPx()) }, onClose, PopupProperties(focusable = true)) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        Card(Modifier.width(420.dp)) {
            Row(Modifier.padding(6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).background(c.code).padding(horizontal = 12.dp), Alignment.CenterStart) {
                    if (typed.text.isEmpty()) Words(t("link_address"), color = c.muted)
                    BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) false else when (e.key) { Key.Enter, Key.NumPadEnter -> { done(typed.text); true }; Key.Escape -> { onClose(); true }; else -> false }
                    }, textStyle = TextStyle(c.text, 15.sp, fontFamily = LocalLetters.current.latin, textDirection = TextDirection.Ltr), singleLine = true, cursorBrush = SolidColor(c.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                }
                Box(Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp)).background(c.fill).press(t("save")) { done(typed.text) }.padding(horizontal = 16.dp), Alignment.Center) { Words(t("save"), color = c.onFill, weight = FontWeight.SemiBold) }
                if (here != null) Tool("trash_2", t("link_remove")) { done("") }
            }
        }
    }
}

