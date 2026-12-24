package io.github.mabdulwahed.notati.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.byName
import io.github.mabdulwahed.notati.data.normalize
import io.github.mabdulwahed.notati.data.searchWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Filter { FOLDER, LABEL, ATTACHMENT }
private const val INBOX = "" // a folder's id is never empty

/** Normalising a long note takes time, so the result is kept for as long as the note stays the same. */
private class Normalized {
    private val kept = HashMap<String, Pair<Note, String>>()
    @Synchronized fun of(note: Note) = kept[note.id]?.takeIf { it.first === note }?.second
        ?: normalize("${note.title}\n${note.text}\n${note.attachments.joinToString("\n") { it.name }}").also { kept[note.id] = note to it }
}
private val normalized = Normalized()

@Composable
fun SearchScreen(app: AppState) {
    val c = LocalColors.current
    val store = app.store
    val field = rememberTextFieldState()
    val query = field.text.toString()
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var label by rememberSaveable { mutableStateOf<String?>(null) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf<Filter?>(null) }
    val words = remember(query) { searchWords(query) }
    val searching = words.isNotEmpty() || folder != null || label != null || type != null
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty()) focus.requestFocus() }

    // Null until the first search is done.
    val found by produceState<List<Note>?>(null, words, folder, label, type, store.notes, store.folders, store.labels, app.prefs.sort) {
        val (notes, folders, labels) = Triple(store.notes, store.folders.associateBy { it.id }, store.labels.associateBy { it.id })
        val order = app.prefs.sort.order
        val inbox = normalize(app.context.getString(R.string.notes))
        value = if (!searching) null else withContext(Dispatchers.Default) {
            val names = (folders.values.map { it.id to it.name } + labels.values.map { it.id to it.name }).associate { (id, name) -> id to normalize(name) }
            notes.filter { n ->
                !n.trashed && (label == null || label in n.labels) && (folder == null || if (folder == INBOX) n.folderId !in folders else n.folderId == folder) &&
                    (type == null || n.attachments.any { it.type == type }) && words.all { w ->
                        w in normalized.of(n) || n.labels.any { w in names[it].orEmpty() } || w in (names[n.folderId] ?: inbox)
                    }
            }.sortedWith(order)
        }
    }

    Column(Modifier.fillMaxSize().background(c.page).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp, 4.dp, 18.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(R.drawable.ic_chevron_right, stringResource(R.string.close)) { app.back(Screen.Search) }
            Row(Modifier.weight(1f).height(48.dp).background(c.field, RoundedCornerShape(14.dp)).padding(start = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_search, null, c.muted, 20.dp)
                val hint = stringResource(R.string.search)
                BasicTextField(
                    field, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint }, lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(c.fill),
                    textStyle = LocalTextStyle.current.copy(color = c.text, fontSize = 17.sp, textDirection = TextDirection.ContentOrRtl),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), onKeyboardAction = { keyboard.clearFocus() },
                    decorator = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (query.isEmpty()) Text(hint, color = c.muted, fontSize = 17.sp); inner() } },
                )
                if (query.isNotEmpty()) GlyphButton(R.drawable.ic_x, stringResource(R.string.search_clear), tint = c.muted) { field.clearText(); focus.requestFocus() } else Spacer(Modifier.width(4.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(18.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
            FilterButton(R.drawable.ic_folder, if (folder == INBOX) stringResource(R.string.notes) else store.folders.find { it.id == folder }?.name, R.string.folder) { sheet = Filter.FOLDER }
            FilterButton(R.drawable.ic_tag, store.labels.find { it.id == label }?.name, R.string.label) { sheet = Filter.LABEL }
            FilterButton(R.drawable.ic_paperclip, type?.let { stringResource(typeName(it)) }, R.string.attachment) { sheet = Filter.ATTACHMENT }
        }
        val list = found
        when {
            !searching -> EmptyText(stringResource(R.string.search_hint))
            list == null -> Unit
            list.isEmpty() -> EmptyText(stringResource(R.string.search_none))
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 24.dp)) {
                item { GroupTitle(app.countText(list.size)) }
                itemsIndexed(list, { _, n -> n.id }) { i, note ->
                    NoteCard(app, note, false, cardShape(i == 0, i == list.lastIndex), false, words = words, showFolder = true) { keyboard.clearFocus(); app.open(Screen.Editor(note.id)) }
                    if (i < list.lastIndex) Box(Modifier.background(c.card).padding(start = 16.dp)) { HorizontalDivider(color = c.line) }
                }
            }
        }
    }

    when (sheet) {
        Filter.FOLDER -> FolderPicker(app, stringResource(R.string.folder), folder?.let { setOf(it.ifEmpty { null }) }.orEmpty(), { sheet = null }, { folder = null }) { folder = it ?: INBOX }
        Filter.LABEL -> Sheet(stringResource(R.string.label), { sheet = null }) {
            Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
                PickRow(null, stringResource(R.string.any), label == null) { label = null; sheet = null }
                for (l in store.labels.sortedWith(compareBy(byName) { it.name })) PickRow(R.drawable.ic_tag, l.name, l.id == label, tint = c.labelText(l.color)) { label = l.id; sheet = null }
            }
        }
        Filter.ATTACHMENT -> Sheet(stringResource(R.string.attachment), { sheet = null }) {
            CardColumn {
                PickRow(null, stringResource(R.string.any), type == null) { type = null; sheet = null }
                for ((t, icon) in listOf("image" to R.drawable.ic_image, "video" to R.drawable.ic_film, "file" to R.drawable.ic_file)) PickRow(icon, stringResource(typeName(t)), t == type) { type = t; sheet = null }
            }
        }
        null -> Unit
    }
}

private fun typeName(type: String) = when (type) { "image" -> R.string.images; "video" -> R.string.videos; else -> R.string.documents }

@Composable
private fun RowScope.FilterButton(icon: Int, chosen: String?, name: Int, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(
        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (chosen != null) c.soft else c.card).selectable(chosen != null, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Glyph(icon, null, c.accent, 18.dp)
        Text(chosen ?: stringResource(name), color = if (chosen != null) c.accent else c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
