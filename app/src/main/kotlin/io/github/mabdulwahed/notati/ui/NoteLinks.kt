package io.github.mabdulwahed.notati.ui

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.editor.LinkedNote
import io.github.mabdulwahed.notati.text.*

/** What a note is called where another speaks of it: its title, or its first words. */
fun Context.nameOf(note: Note) = note.title.ifBlank {
    // The words can hold the name of a locked note.
    if (NOTE_LINK in note.body) "" else note.text.replace(ATOM, ' ').replace("\t", " · ").lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
}.trim().take(120).ifEmpty { note.attachments.firstOrNull()?.name ?: getString(R.string.untitled) }

/** The name that a link to a note shows. `hidden` are the folders that are locked now. Null for a note that is not here. */
fun Context.nameOfLinked(store: Store, id: String, hidden: Set<String>): String? {
    val note = store.note(id) ?: return null
    return if (note.folderId in hidden) getString(R.string.locked_note) else nameOf(note)
}

/** The note with the names that the notes it links to have now, for a place that only shows it. */
fun Context.named(store: Store, note: Note, hidden: Set<String>): Note {
    if (NOTE_LINK !in note.body) return note
    val doc = parseHtml(note.body)
    val now = doc.nameLinks { nameOfLinked(store, it, hidden) }
    return if (now == doc) note else now.write().let { note.copy(body = it.html, text = it.text) }
}

fun AppState.named(note: Note) = context.named(store, note, hidden)

@Composable
fun AppState.shown(note: Note): Note = if (NOTE_LINK !in note.body) note else remember(note, store.notes, hidden) { named(note) }

/** Where a note is: "ملاحظة · العمل". */
private fun AppState.folderName(note: Note) = store.folders.find { it.id == note.folderId }?.name ?: inboxName

fun AppState.linked(id: String): LinkedNote {
    val note = current(id) ?: return LinkedNote(LinkedNote.State.GONE)
    return when {
        note.folderId != null && note.folderId in hidden -> LinkedNote(LinkedNote.State.LOCKED, context.getString(R.string.locked_note_open))
        note.trashed -> LinkedNote(LinkedNote.State.TRASHED, context.getString(R.string.in_trash))
        else -> LinkedNote(LinkedNote.State.HERE, context.getString(R.string.note_in, folderName(note)))
    }
}

/** A note that links to another, with the words around the link and where its name is in them. */
class Mention(val note: Note, val around: Pair<String, IntRange>?)

/** The notes that may be seen now and link to this one, the last edited first. */
fun AppState.mentions(id: String): List<Mention> = notes.filter { !it.trashed && it.id != id && "${noteHref(id)}\"" in it.body }.sortedByDescending { it.updatedAt }
    .map { Mention(it, parseHtml(named(it).body).aroundLink(id)) }

@Composable
fun Mentions(app: AppState, id: String, onOpen: (String) -> Unit) {
    val c = LocalColors.current
    val list = remember(app.store.notes, app.hidden, id) { app.mentions(id) }
    if (list.isEmpty()) return
    Column(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Glyph(R.drawable.ic_corner_up_right, null, c.muted, 18.dp)
            Text(stringResource(R.string.mentioned_in), color = c.muted, fontSize = 15.sp)
        }
        Column(Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp))) {
            for ((i, mention) in list.withIndex()) key(mention.note.id) {
                if (i > 0) HorizontalDivider(Modifier.padding(start = 50.dp), color = c.line)
                val about = mention.around?.let { (words, name) -> buildAnnotatedString { append(words); addStyle(SpanStyle(c.accent), name.first, name.last + 1) } } ?: buildAnnotatedString { append(app.folderName(mention.note)) }
                NoteRow(app.context.nameOf(mention.note), { Text(about, color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = fromSide()) }) { onOpen(mention.note.id) }
            }
        }
    }
}

@Composable
private fun NoteRow(name: String, about: @Composable () -> Unit, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(14.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_notebook_text, null, c.accent, 22.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(name, Modifier.fillMaxWidth(), c.text, fontSize = sizeOf(name, 16), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = fromSide())
            about()
        }
    }
}

private const val MOST = 50

/** The notes to link to, but not `except`: those edited last, or those with the words that are typed, first in their names. */
@Composable
fun NotePicker(app: AppState, except: String, onClose: () -> Unit, onChoose: (Note) -> Unit) = Sheet(stringResource(R.string.link_note), onClose) {
    val c = LocalColors.current
    val field = rememberTextFieldState()
    val query = field.text.toString()
    val words = remember(query) { searchWords(query) }
    val names = remember(app.notes) { app.notes.filter { !it.trashed && it.id != except && !it.isEmpty }.sortedByDescending { it.updatedAt }.map { it to normalize(app.context.nameOf(it)) } }
    val list = remember(names, words) {
        if (words.isEmpty()) names.take(MOST).map { it.first }
        else {
            val (named, others) = names.partition { (_, name) -> words.all { it in name } }
            (named + others.filter { (note, name) -> normalize(app.named(note).text).let { text -> words.all { it in text || it in name } } }).take(MOST).map { it.first }
        }
    }
    val hint = stringResource(R.string.search)
    Row(Modifier.fillMaxWidth().height(48.dp).background(c.field, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_search, null, c.muted, 20.dp)
        BasicTextField(
            field, Modifier.weight(1f).semantics { contentDescription = hint }, lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(c.fill),
            textStyle = LocalTextStyle.current.copy(color = c.text, fontSize = 17.sp, textDirection = byContent()), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            decorator = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (query.isEmpty()) Text(hint, color = c.muted, fontSize = 17.sp); inner() } },
        )
    }
    if (words.isEmpty()) Text(stringResource(R.string.last_notes), Modifier.padding(4.dp, 14.dp, 4.dp, 8.dp), c.muted, fontSize = 14.sp) else Spacer(Modifier.height(14.dp))
    if (list.isEmpty()) Text(stringResource(R.string.link_note_none), Modifier.padding(4.dp, 8.dp), c.muted, fontSize = 16.sp)
    LazyColumn(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.card)) {
        itemsIndexed(list, key = { _, note -> note.id }) { i, note ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 50.dp), color = c.line)
            NoteRow(app.context.nameOf(note), { Text("${dateText(LocalContext.current, note.updatedAt, true)} · ${app.folderName(note)}", color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }) { onChoose(note); onClose() }
        }
    }
}
