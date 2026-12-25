package io.github.mabdulwahed.notati.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.draw.*
import io.github.mabdulwahed.notati.text.*

@Composable
internal fun AttachPanel(onPicture: () -> Unit, onCamera: () -> Unit, onScan: () -> Unit, onFile: () -> Unit, onRecord: () -> Unit, onDraw: () -> Unit, onTable: () -> Unit, onNote: () -> Unit) {
    val c = LocalColors.current
    val all = listOf(
        Triple(R.drawable.ic_image, R.string.attach_picture, onPicture),
        Triple(R.drawable.ic_camera, R.string.attach_camera, onCamera),
        Triple(R.drawable.ic_scan_line, R.string.attach_scan, onScan),
        Triple(R.drawable.ic_file, R.string.attach_file, onFile),
        Triple(R.drawable.ic_mic, R.string.attach_record, onRecord),
        Triple(R.drawable.ic_signature, R.string.draw, onDraw),
        Triple(R.drawable.ic_table, R.string.table, onTable),
        Triple(R.drawable.ic_notebook_text, R.string.attach_note, onNote),
    )
    Column(Modifier.fillMaxWidth().background(c.page).padding(8.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        for (row in all.chunked(4)) Row(Modifier.fillMaxWidth()) {
            for ((icon, name, onClick) in row) Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(4.dp, 8.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).background(c.card, RoundedCornerShape(16.dp)), Alignment.Center) { Glyph(icon, null, c.accent) }
                Text(stringResource(name), color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Over the keyboard while a cell of a table is written in. */
@Composable
internal fun TableBar(open: OpenNote, onMore: () -> Unit) {
    val c = LocalColors.current
    val cells = open.cells
    val at = open.cell ?: return
    open.doc // the last cell is another one once rows or columns are added
    @Composable
    fun Key(icon: Int, name: Int, text: Boolean = false, tint: Color = c.accent, enabled: Boolean = true, onClick: () -> Unit) {
        val said = stringResource(name)
        Row(
            Modifier.height(48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(c.card).clickable(enabled, role = Role.Button, onClick = onClick).then(if (text) Modifier else Modifier.semantics { contentDescription = said }).padding(horizontal = if (text) 10.dp else 0.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            Glyph(icon, null, if (enabled) tint else c.muted.copy(alpha = .4f), if (text) 18.dp else 24.dp)
            if (text) Text(said, color = c.text, fontSize = 16.sp, maxLines = 1)
        }
    }
    HorizontalDivider(color = c.line)
    Row(Modifier.fillMaxWidth().background(c.page).navigationBarsPadding().padding(10.dp, 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Key(backwards(), R.string.cell_before, tint = c.text, enabled = cells.canStep(-1)) { cells.step(-1) }
        Key(onwards(), R.string.cell_after, tint = c.text, enabled = cells.canStep(1)) { cells.step(1) }
        Key(R.drawable.ic_plus, R.string.a_row, true) { cells.addRow(at.row + 1) }
        Key(R.drawable.ic_plus, R.string.a_column, true) { cells.addColumn(at.column + 1) }
        Key(R.drawable.ic_ellipsis, R.string.table, onClick = onMore)
        Key(R.drawable.ic_chevron_down, R.string.table_leave, tint = c.muted) { open.keyboard(false); cells.close() }
    }
}

@Composable
internal fun TableSheet(open: OpenNote, onClose: () -> Unit) {
    val c = LocalColors.current
    open.doc
    val at = open.cell
    val table = open.cells.table
    if (at == null || table == null) return LaunchedEffect(Unit) { onClose() }
    val cells = open.cells
    fun then(work: () -> Unit): () -> Unit = { work(); onClose() }
    Sheet(stringResource(R.string.the_table), onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            CardColumn {
                MenuRow(R.drawable.ic_between_horizontal_start, stringResource(R.string.row_above), onClick = then { cells.addRow(at.row) })
                HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
                MenuRow(R.drawable.ic_between_vertical_start, stringResource(R.string.column_before), onClick = then { cells.addColumn(at.column) })
                HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
                Row(Modifier.fillMaxWidth().toggleable(table.header, role = Role.Switch) { cells.setHeader(it) }.heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_panel_top, null, c.accent, 22.dp)
                    Text(stringResource(R.string.first_row_heads), Modifier.weight(1f), c.text, fontSize = 17.sp)
                    AppSwitch(table.header)
                }
            }
            CardColumn {
                // The last row or column goes with the table.
                if (table.rows.size > 1) { MenuRow(R.drawable.ic_rows_2, stringResource(R.string.row_delete), c.red, onClick = then { cells.removeRow() }); HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
                if (table.columns > 1) { MenuRow(R.drawable.ic_columns_2, stringResource(R.string.column_delete), c.red, onClick = then { cells.removeColumn() }); HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
                MenuRow(R.drawable.ic_trash_2, stringResource(R.string.table_delete), c.red, onClick = then { cells.removeTable() })
            }
        }
    }
}

@Composable
internal fun FormatPanel(open: OpenNote, onLink: () -> Unit, onClose: () -> Unit) {
    val c = LocalColors.current
    val s = open.state
    val body = open.body
    fun mark(style: Style): () -> Unit = { body.toggle(style) }
    fun list(kind: ListKind): () -> Unit = { body.change { d, a, b -> d.toggleList(kind, a, b) } }
    fun align(to: String): () -> Unit = { body.change { d, a, b -> d.setAlign(to, a, b) } }
    Column(Modifier.fillMaxWidth().background(c.page).padding(16.dp, 4.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.format), Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            GlyphButton(R.drawable.ic_x, stringResource(R.string.close), tint = c.muted, onClick = onClose)
        }
        Pieces {
            for ((level, name) in listOf(1 to R.string.heading_large, 2 to R.string.heading_small, 0 to R.string.plain)) Piece(s.heading == level || level == 2 && s.heading > 2, { body.change { d, a, b -> d.setHeading(level, a, b) } }) {
                Text(stringResource(name), color = it, fontSize = 16.sp, fontWeight = if (level > 0) FontWeight.SemiBold else null, maxLines = 1)
            }
        }
        Pieces {
            Tool(R.drawable.ic_bold, R.string.bold, Style.BOLD in s.styles, onClick = mark(Style.BOLD))
            Tool(R.drawable.ic_italic, R.string.italic, Style.ITALIC in s.styles, onClick = mark(Style.ITALIC))
            Tool(R.drawable.ic_underline, R.string.underline, Style.UNDERLINE in s.styles, onClick = mark(Style.UNDERLINE))
            Tool(R.drawable.ic_strikethrough, R.string.strike, Style.STRIKE in s.styles, onClick = mark(Style.STRIKE))
            Tool(R.drawable.ic_highlighter, R.string.highlight, Style.HIGHLIGHT in s.styles, onClick = mark(Style.HIGHLIGHT))
        }
        Pieces {
            Tool(R.drawable.ic_list, R.string.bullets, s.list == ListKind.BULLETS, onClick = list(ListKind.BULLETS))
            Tool(R.drawable.ic_list_ordered, R.string.numbers, s.list == ListKind.NUMBERS, onClick = list(ListKind.NUMBERS))
            Tool(R.drawable.ic_list_checks, R.string.tasks, s.list == ListKind.TASKS, onClick = list(ListKind.TASKS))
            Tool(R.drawable.ic_list_collapse, R.string.section, s.section) { body.edit { d, a, b -> if (s.section) Edited(d.unsetSection(d.lineAt(a)), a, b) else d.addSection(a, b) } }
        }
        Pieces {
            Tool(R.drawable.ic_align_right, R.string.align_right, s.align == "right", onClick = align("right"))
            Tool(R.drawable.ic_align_center, R.string.align_center, s.align == "center", onClick = align("center"))
            Tool(R.drawable.ic_align_left, R.string.align_left, s.align == "left", onClick = align("left"))
            Tool(R.drawable.ic_quote, R.string.quote, s.quote) { body.change { d, a, b -> d.toggleQuote(a, b) } }
            Tool(R.drawable.ic_code, R.string.code, s.code) { body.change { d, a, b -> d.toggleCode(a, b) } }
            Tool(R.drawable.ic_link, R.string.link, s.link != null, onClick = onLink)
        }
        Pieces {
            Tool(R.drawable.ic_undo_2, R.string.undo, false, s.canUndo) { body.undo() }
            Tool(R.drawable.ic_redo_2, R.string.redo, false, s.canRedo) { body.redo() }
            Tool(R.drawable.ic_remove_formatting, R.string.clear_format, false) { body.change { d, a, b -> d.clearFormat(a, b) } }
        }
    }
}

@Composable
private fun Pieces(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(LocalColors.current.line), Arrangement.spacedBy(1.dp), content = content)

@Composable
private fun RowScope.Piece(on: Boolean, onClick: () -> Unit, enabled: Boolean = true, content: @Composable (Color) -> Unit) {
    val c = LocalColors.current
    Box(Modifier.weight(1f).fillMaxHeight().background(c.card).background(if (on) c.soft else Color.Transparent).selectable(on, enabled, Role.Button, onClick = onClick), Alignment.Center) {
        content(if (!enabled) c.muted.copy(alpha = .4f) else if (on) c.accent else c.text)
    }
}

@Composable
private fun RowScope.Tool(icon: Int, name: Int, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) =
    Piece(on, onClick, enabled) { Glyph(icon, stringResource(name), it, 22.dp) }

@Composable
internal fun LinkMenu(open: OpenNote, link: Mark, readOnly: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = LocalColors.current
    val doc = open.doc
    val href = link.href!!
    // What the menu was opened for may have changed under it.
    val line = if (link.end <= doc.text.length) doc.lineAt(link.start) else return
    val bare = link in doc.bareLinks
    val divider = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
    Sheet(siteOf(href).ifEmpty { href }, onClose) {
        CardColumn {
            MenuRow(R.drawable.ic_globe, stringResource(R.string.link_open)) { onClose(); open.body.onOpenLink(href) }
            divider()
            MenuRow(R.drawable.ic_copy, stringResource(R.string.link_copy)) { onClose(); context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, href)) }
            divider()
            MenuRow(R.drawable.ic_share, stringResource(R.string.share)) { onClose(); open.shareLink(href) }
            if (readOnly) return@CardColumn
            divider()
            if (doc.loneLink(line) == link) {
                val card = doc.cardOf(line) == link
                MenuRow(if (card) R.drawable.ic_type else R.drawable.ic_image, stringResource(if (card) R.string.link_as_text else R.string.link_as_card)) { onClose(); open.body.change { d, _, _ -> d.showLinkAsText(line, card) } }
                divider()
            }
            MenuRow(R.drawable.ic_trash_2, stringResource(if (bare) R.string.link_delete else R.string.link_remove), c.red) { onClose(); open.body.edit { d, a, b -> d.withoutLink(link, a, b) } }
        }
    }
}

@Composable
internal fun NoteLinkMenu(open: OpenNote, link: Mark, readOnly: Boolean, onClose: () -> Unit, onOpen: () -> Unit, onOther: () -> Unit) {
    val c = LocalColors.current
    val doc = open.doc
    val line = if (link.end <= doc.text.length) doc.lineAt(link.start) else return
    val divider = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
    Sheet(doc.text.substring(link.start, link.end), onClose) {
        CardColumn {
            MenuRow(R.drawable.ic_notebook_text, stringResource(R.string.note_open)) { onClose(); onOpen() }
            if (readOnly) return@CardColumn
            divider()
            MenuRow(R.drawable.ic_repeat, stringResource(R.string.link_other)) { onClose(); onOther() }
            divider()
            if (doc.loneLink(line) == link) {
                val card = doc.cardOf(line) == link
                MenuRow(if (card) R.drawable.ic_type else R.drawable.ic_image, stringResource(if (card) R.string.link_as_text else R.string.link_as_card)) { onClose(); open.body.change { d, _, _ -> d.showLinkAsText(line, card) } }
                divider()
            }
            MenuRow(R.drawable.ic_unlink, stringResource(R.string.note_unlink), c.red) { onClose(); open.body.edit { d, a, b -> d.withoutLink(link, a, b) } }
        }
    }
}

@Composable
internal fun LinkSheet(now: String?, onClose: () -> Unit, onSet: (String?) -> Unit) {
    val c = LocalColors.current
    var address by remember { mutableStateOf(now ?: "") }
    fun save() = if (address.isBlank()) onClose() else onSet(address.trim())
    Sheet(null, onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.link_address)) }, singleLine = true,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { save() },
            )
            Button(::save, Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.save), fontSize = 16.sp) }
            if (now != null) TextButton({ onSet(null) }, Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.link_remove), fontSize = 16.sp) }
        }
    }
}

/** What is done to the note as a whole. Without `onCopy` and `onArchive` it is still empty. */
@Composable
internal fun NoteMenu(note: Note, onClose: () -> Unit, onColor: (String) -> Unit, onQuick: () -> Unit, onMove: () -> Unit, onCopy: (() -> Unit)?, onShare: (() -> Unit)?, onArchive: (() -> Unit)?, onDelete: () -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    fun then(work: () -> Unit): () -> Unit = { onClose(); work() }
    Sheet(context.nameOf(note), onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            Column {
                Text(stringResource(R.string.note_color), Modifier.padding(start = 4.dp, bottom = 6.dp), c.muted, fontSize = 15.sp)
                // The page behind takes the colour at once, so the menu stays for trying another.
                CardColumn { Box(Modifier.padding(10.dp, 8.dp)) { NoteColors(note.color, onColor) } }
            }
            CardColumn {
                val divider = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
                MenuRow(R.drawable.ic_zap, stringResource(if (note.quick) R.string.quick_remove else R.string.quick_add), onClick = then(onQuick))
                divider()
                MenuRow(R.drawable.ic_folder_input, stringResource(R.string.move), onClick = then(onMove))
                if (onCopy != null) { divider(); MenuRow(R.drawable.ic_copy, stringResource(R.string.copy_note), onClick = then(onCopy)) }
                if (onShare != null) { divider(); MenuRow(R.drawable.ic_share, stringResource(R.string.share), onClick = then(onShare)) }
                if (onArchive != null) {
                    divider()
                    MenuRow(if (note.archived) R.drawable.ic_archive_restore else R.drawable.ic_archive, stringResource(if (note.archived) R.string.do_unarchive else R.string.do_archive), onClick = then(onArchive))
                }
            }
            CardColumn { MenuRow(R.drawable.ic_trash_2, stringResource(R.string.delete), c.red, onClick = then(onDelete)) }
        }
    }
}
