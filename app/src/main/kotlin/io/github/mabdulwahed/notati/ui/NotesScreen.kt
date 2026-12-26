package io.github.mabdulwahed.notati.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The notes of a folder, a label or one of the places that gather them. */
@Composable
fun NotesScreen(app: AppState, place: Place) {
    val c = LocalColors.current
    val store = app.store
    val name = app.nameOf(place)
    LaunchedEffect(name) { if (name == null) app.back(Screen.Notes(place)) }
    if (name == null) return

    val gathered = place == Place.Archive || place == Place.Trash
    val notes = remember(store.notes, store.folders, app.hidden, app.prefs.sort) { app.notesIn(place).sortedWith(app.prefs.sort.order) }
    val (pinned, others) = remember(notes) { notes.partition { it.pinned && !gathered } }
    val grid = place.key in app.prefs.grids
    var selected by remember { mutableStateOf(emptySet<String>()) }
    val chosen = notes.filter { it.id in selected } // only what is on screen, so nothing out of sight is ever changed
    var newFolder by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Folder?>(null) }
    var clearing by remember { mutableStateOf(false) }
    val inside = remember(store.folders, place) { if (place is Place.InFolder) childrenOf(store.folders)[place.id].orEmpty() else emptyList() }
    val counts = remember(store.notes, store.folders, app.hidden) { app.folderCounts() }
    val path = remember(store.folders, place) { if (place is Place.InFolder) ancestors(place.id, store.folders) else emptyList() }
    BackHandler(chosen.isNotEmpty()) { selected = emptySet() }

    Box(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Column {
            if (chosen.isNotEmpty()) SelectionBar(app, chosen, place == Place.Trash) { selected = emptySet() }
            else Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(path.lastOrNull()?.name ?: stringResource(R.string.app_title), Modifier.weight(1f)) { app.back(Screen.Notes(place)) }
                if (place is Place.InFolder) GlyphButton(R.drawable.ic_folder_plus, stringResource(R.string.new_subfolder)) { newFolder = true }
                GlyphButton(if (grid) R.drawable.ic_list else R.drawable.ic_layout_grid, stringResource(if (grid) R.string.list_view else R.string.grid_view)) { app.prefs.toggleGrid(place.key) }
                SortButton(app.prefs)
            }
            val header: @Composable () -> Unit = {
                Column {
                    if (path.isNotEmpty()) PathLine(app, path, name)
                    Text(name, Modifier.padding(vertical = 4.dp).fillMaxWidth().semantics { heading() }, c.text, fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, style = fromSide())
                    if (place == Place.Trash) Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.trash_hint), Modifier.weight(1f), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
                        if (notes.isNotEmpty()) TextButton({ clearing = true }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.trash_clear), color = c.red, fontSize = 16.sp) }
                    } else SearchButton { app.open(Screen.Search) }
                    if (inside.isNotEmpty()) FlowRow(Modifier.padding(bottom = 18.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        for (f in inside) FolderButton(f, counts[f.id] ?: 0, f.id in app.hidden, { app.whenOpen(f.id in app.hidden) { menu = f } }) { if (chosen.isEmpty()) app.open(Screen.Notes(Place.InFolder(f.id))) }
                    }
                }
            }
            val card: @Composable (Note, Shape, Boolean, Modifier) -> Unit = { note, shape, small, modifier ->
                NoteCard(app, note, note.id in selected, shape, small, modifier, showFolder = place !is Place.InFolder && place != Place.Inbox, onTask = if (chosen.isEmpty() && !note.trashed) ({ app.tick(note, it) }) else null, onLong = { selected = selected.toggled(note.id) }) {
                    if (chosen.isEmpty()) app.open(Screen.Editor(note.id)) else selected = selected.toggled(note.id)
                }
            }
            val room = PaddingValues(18.dp, 0.dp, 18.dp, 112.dp)
            if (grid) BoxWithConstraints(Modifier.weight(1f)) {
                // As many as fit at 160dp each, with 12dp between them
                val columns = maxOf(1, ((maxWidth - 24.dp) / 172.dp).toInt())
                LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(columns), Modifier.fillMaxSize(), contentPadding = room, verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item(key = "header", span = StaggeredGridItemSpan.FullLine) { header() }
                    if (pinned.isNotEmpty()) item(key = "pinned", span = StaggeredGridItemSpan.FullLine) { GroupTitle(stringResource(R.string.pinned), R.drawable.ic_pin) }
                    items(pinned, { it.id }) { card(it, RoundedCornerShape(18.dp), true, Modifier.animateItem()) }
                    fillRow("pinned", columns - pinned.size)
                    if (pinned.isNotEmpty() && others.isNotEmpty()) item(key = "others", span = StaggeredGridItemSpan.FullLine) { GroupTitle(stringResource(R.string.notes)) }
                    items(others, { it.id }) { card(it, RoundedCornerShape(18.dp), true, Modifier.animateItem()) }
                    fillRow("others", columns - others.size)
                    if (notes.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) { Empty(place) }
                }
            } else LazyColumn(Modifier.weight(1f), contentPadding = room) {
                item(key = "header") { header() }
                for (group in listOf(pinned, others)) {
                    if (pinned.isNotEmpty() && group.isNotEmpty()) item(key = if (group === pinned) "pinned" else "others") {
                        if (group === pinned) GroupTitle(stringResource(R.string.pinned), R.drawable.ic_pin) else GroupTitle(stringResource(R.string.notes))
                    }
                    items(group, { it.id }) { note ->
                        val shape = RoundedCornerShape(18.dp)
                        // Space between the notes, since a line inside one card did not tell them apart.
                        Box(Modifier.animateItem().padding(bottom = 12.dp)) {
                            Swipe(note, chosen.isEmpty() && place != Place.Trash, shape, onArchive = { app.archive(listOf(note), !note.archived) }) { card(note, shape, false, Modifier) }
                        }
                    }
                }
                if (notes.isEmpty()) item(key = "empty") { Empty(place) }
            }
        }
        if (!gathered) NewNoteButton(Modifier.align(Alignment.BottomEnd)) { app.newNote(place) }
    }
    menu?.let { FolderSheet(app, it) { menu = null } }
    if (newFolder) NewFolderSheet(app, (place as Place.InFolder).id) { newFolder = false }
    if (clearing) Confirm(stringResource(R.string.trash_clear_confirm), null, stringResource(R.string.delete_forever), { clearing = false }) { store.deleteForever(notes) }
}

/** A folder in a folder. It has a frame and no card, so that it is not taken for a note. */
@Composable
private fun FolderButton(folder: Folder, count: Int, locked: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val c = LocalColors.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.clip(shape).border(1.dp, c.accent.copy(alpha = .45f), shape)
            .combinedClickable(role = Role.Button, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLong() }, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Glyph(folderIcon(folder.icon), null, c.accent, 20.dp)
        Text(folder.name, Modifier.weight(1f, fill = false), c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (locked) Glyph(R.drawable.ic_lock, stringResource(R.string.folder_locked), c.muted, 16.dp) else Text("$count", color = c.muted, fontSize = 15.sp)
    }
}

/**
 * Empty items for the columns that a few notes leave without a card. The grid takes what is above them, the title
 * and the search field, for the last thing in such a column, and holds it in place while the notes scroll over it.
 */
private fun LazyStaggeredGridScope.fillRow(group: String, left: Int) {
    if (left > 0) items(left, { "$group-room-$it" }) { Spacer(Modifier.height(1.dp)) }
}

@Composable
fun BackButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = LocalColors.current
    Box(modifier) {
        Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(backwards(), null, c.accent, 28.dp)
            Text(text, color = c.accent, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PathLine(app: AppState, path: List<Folder>, name: String) {
    val c = LocalColors.current
    FlowRow(verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
        @Composable fun part(text: String, onClick: () -> Unit) {
            Text(text, Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(4.dp, 6.dp), c.muted, fontSize = 14.sp)
            Glyph(onwards(), null, c.muted, 14.dp)
        }
        part(stringResource(R.string.app_title)) { app.home() }
        for (f in path) part(f.name) { app.open(Screen.Notes(Place.InFolder(f.id))) }
        Text(name, Modifier.padding(4.dp, 6.dp), c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SortButton(prefs: Prefs) = Box {
    val c = LocalColors.current
    var open by remember { mutableStateOf(false) }
    GlyphButton(R.drawable.ic_arrow_up_down, stringResource(R.string.sort)) { open = true }
    DropdownMenu(open, { open = false }, shape = RoundedCornerShape(18.dp), containerColor = c.card) {
        Text(stringResource(R.string.sort), Modifier.padding(16.dp, 6.dp), c.muted, fontSize = 14.sp)
        for (sort in Sort.entries) DropdownMenuItem(
            { Text(stringResource(sort.label), color = c.text, fontSize = 17.sp) }, { prefs.chooseSort(sort); open = false }, Modifier.widthIn(min = 220.dp).semantics { this.selected = sort == prefs.sort },
            trailingIcon = if (sort == prefs.sort) ({ Glyph(R.drawable.ic_check, null, c.accent, 22.dp) }) else null,
        )
    }
}

@Composable
private fun Empty(place: Place) = EmptyText(stringResource(when (place) {
    Place.All -> R.string.empty_all; Place.Inbox -> R.string.empty_inbox; Place.Quick -> R.string.empty_quick; Place.Todo -> R.string.empty_todo
    Place.Archive -> R.string.empty_archive; Place.Trash -> R.string.empty_trash; is Place.InFolder -> R.string.empty_folder; is Place.WithLabel -> R.string.empty_label
}))

@Composable
fun EmptyText(text: String) = Text(text, Modifier.fillMaxWidth().padding(24.dp, 72.dp), LocalColors.current.muted, fontSize = 17.sp, textAlign = TextAlign.Center, lineHeight = 26.sp)

@Composable
private fun SelectionBar(app: AppState, notes: List<Note>, inTrash: Boolean, onClose: () -> Unit) {
    val c = LocalColors.current
    var color by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(56.dp).background(c.soft).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(R.drawable.ic_x, stringResource(R.string.selection_cancel), onClick = onClose)
        Text("${notes.size}", Modifier.weight(1f).padding(horizontal = 4.dp), c.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        if (inTrash) {
            GlyphButton(R.drawable.ic_rotate_ccw, stringResource(R.string.restore)) { app.restore(notes); onClose() }
            GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete_forever), tint = c.red) { forever = true }
        } else {
            val pinned = notes.all { it.pinned }
            val archived = notes.all { it.archived }
            GlyphButton(if (pinned) R.drawable.ic_pin_off else R.drawable.ic_pin, stringResource(if (pinned) R.string.unpin else R.string.pin)) { app.pin(notes, !pinned); onClose() }
            // On a narrower phone it is only in the menu of the note.
            if (LocalConfiguration.current.screenWidthDp >= 380) notes.all { it.quick }.let { on ->
                GlyphButton(R.drawable.ic_zap, stringResource(if (on) R.string.quick_remove else R.string.quick_add), on = on) { app.quick(notes, !on); onClose() }
            }
            GlyphButton(R.drawable.ic_palette, stringResource(R.string.note_color)) { color = true }
            GlyphButton(R.drawable.ic_folder_input, stringResource(R.string.move)) { move = true }
            GlyphButton(if (archived) R.drawable.ic_archive_restore else R.drawable.ic_archive, stringResource(if (archived) R.string.do_unarchive else R.string.do_archive)) { app.archive(notes, !archived); onClose() }
            GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete), tint = c.red) { app.trash(notes); onClose() }
        }
    }
    if (color) ColorPicker(notes.map { it.color }.distinct().singleOrNull(), { color = false }) { app.color(notes, it); onClose() }
    if (move) FolderPicker(app, stringResource(R.string.move), notes.map { n -> n.folderId?.takeIf { id -> app.store.folders.any { it.id == id } } }.toSet().takeIf { it.size == 1 }.orEmpty(), { move = false }) { app.move(notes, it); onClose() }
    if (forever) Confirm(stringResource(R.string.delete_forever_confirm), null, stringResource(R.string.delete_forever), { forever = false }) { app.store.deleteForever(notes); onClose() }
}

/** A push to either side archives the note, or takes it out of the archive. */
@Composable
private fun Swipe(note: Note, on: Boolean, shape: Shape, onArchive: () -> Unit, content: @Composable () -> Unit) {
    val c = LocalColors.current
    // Not the state that is kept with the list: a note brought back by undoing would leave again.
    val state = remember(note.archived) { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled) { it * .35f } }
    SwipeToDismissBox(state, {
        // Only while it is swiped: at rest its yellow showed as a thin line at the card's corners.
        if (state.dismissDirection != SwipeToDismissBoxValue.Settled) Row(Modifier.fillMaxSize().clip(shape).background(c.fill).padding(horizontal = 22.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            val icon = if (note.archived) R.drawable.ic_archive_restore else R.drawable.ic_archive
            Glyph(icon, null, c.onFill); Glyph(icon, null, c.onFill)
        }
    }, gesturesEnabled = on, onDismiss = { onArchive() }) { content() }
}

private const val TASKS_SHOWN = 3

/** What a list shows of a note. `words` are those searched for. */
@Composable
fun NoteCard(app: AppState, note: Note, selected: Boolean, shape: Shape, small: Boolean, modifier: Modifier = Modifier, words: List<String> = emptyList(), showFolder: Boolean = false, showArchived: Boolean = false, below: (@Composable () -> Unit)? = null, onTask: ((Task) -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalColors.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val said = app.shown(note)
    val contents = remember(said, words) { contentsOf(said, words) }
    val links = remember(note.title, note.body) { linksOf(note) }
    val page = links.firstOrNull()
    LaunchedEffect(page) { app.previews.want(listOfNotNull(page)) }
    val preview = page?.let { app.previews[it] }
    // A note with nothing but a link is named after its page.
    val named = contents.title.ifEmpty { page?.let { nameOfPage(context, it, preview) }.orEmpty().ifEmpty { page?.host ?: note.attachments.firstOrNull()?.name ?: stringResource(R.string.untitled) } }
    val labels = app.store.labels.filter { it.id in note.labels }
    val style = fromSide()
    val done = contents.tasks.count { it.done }
    val pictures = note.attachments.filter { it.isPicture }
    val others = note.attachments.size - pictures.size
    val frame =
        modifier.fillMaxWidth().clip(shape).background(c.note(note.color)).background(if (selected) c.soft else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.fill else c.noteEdge, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLong?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } })
            .semantics { this.selected = selected }
    val text: @Composable (Modifier) -> Unit = { m -> Column(m.padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        val folder = if (showFolder) app.store.folders.find { it.id == note.folderId } else null
        if (folder != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(folderIcon(folder.icon), null, c.accent, 14.dp)
            Text(folder.name, Modifier.weight(1f), c.muted, fontSize = sizeOf(folder.name, 14), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
        }
        Row(verticalAlignment = if (small) Alignment.Top else Alignment.CenterVertically) {
            Text(
                marked(named, words), Modifier.weight(1f), c.text,
                fontSize = sizeOf(named, 17), fontWeight = FontWeight.SemiBold, maxLines = if (small) 2 else 1, overflow = TextOverflow.Ellipsis, style = style,
            )
            if (selected) Box(Modifier.padding(start = 8.dp).size(20.dp).background(c.fill, CircleShape), Alignment.Center) { Glyph(R.drawable.ic_check, null, c.onFill, 14.dp) }
            if (note.pinned) Box(Modifier.padding(start = 8.dp)) { Glyph(R.drawable.ic_pin_filled, stringResource(R.string.pinned), c.accent, 16.dp) }
            if (!small) FileCount(others)
        }
        val date = dateText(LocalContext.current, note.updatedAt, true)
        if (small) {
            if (contents.text.isNotEmpty()) Text(marked(contents.text, words), color = c.muted, fontSize = sizeOf(contents.text, 15), lineHeight = 1.45.em, maxLines = 5, overflow = TextOverflow.Ellipsis, style = style)
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(date, color = c.muted, fontSize = 15.sp, maxLines = 1)
            // A text far into a long note is not laid out for one line.
            Text(marked(contents.text.take(300).ifEmpty { if (contents.tasks.isEmpty()) "" else stringResource(R.string.tasks_done, "$done", "${contents.tasks.size}") }, words), Modifier.weight(1f), c.muted, fontSize = sizeOf(contents.text, 15), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
        }
        for (task in contents.tasks.take(TASKS_SHOWN)) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            // A finger's touch counts around it too, up to 48dp.
            val press = if (onTask == null) Modifier else Modifier.toggleable(task.done, remember { MutableInteractionSource() }, null, role = Role.Checkbox) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onTask(task) }.semantics { contentDescription = task.text }
            Box(press.size(26.dp, 34.dp), Alignment.CenterStart) {
                Box(Modifier.size(18.dp).then(if (task.done) Modifier.background(c.fill, CircleShape) else Modifier.border(1.5.dp, c.muted, CircleShape)), Alignment.Center) { if (task.done) Glyph(R.drawable.ic_check, null, c.onFill, 12.dp) }
            }
            Text(marked(task.text, words), color = if (task.done) c.muted else c.text, fontSize = sizeOf(task.text, 15), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style, textDecoration = if (task.done) TextDecoration.LineThrough else null)
        }
        if (contents.tasks.size > TASKS_SHOWN) Text(stringResource(R.string.more_tasks, "${contents.tasks.size - TASKS_SHOWN}"), color = c.muted, fontSize = 14.sp)
        if (page != null) LinkCard(page, preview, Modifier.padding(top = 4.dp), titled = contents.title.isNotEmpty(), more = links.size - 1, narrow = small)
        val reminder = note.reminder?.takeIf { !note.trashed }
        if (reminder != null || labels.isNotEmpty() || (showArchived && note.archived)) FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
            if (showArchived && note.archived) Chip(R.drawable.ic_archive, stringResource(R.string.archive), c.muted, c.field)
            for (label in labels) Chip(R.drawable.ic_tag, label.name, c.labelText(label.color), labelColor(label.color).copy(alpha = .16f))
            if (reminder != null) ReminderChip(reminder)
        }
        below?.invoke()
        if (small) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(date, Modifier.weight(1f), c.muted, fontSize = 13.sp)
            FileCount(others)
        }
    } }
    when {
        pictures.isEmpty() -> text(frame)
        small -> Column(frame) {
            Thumbnail(app, pictures, Modifier.fillMaxWidth().height(120.dp))
            text(Modifier)
        }
        else -> Row(frame) {
            text(Modifier.weight(1f))
            Thumbnail(app, pictures, Modifier.padding(top = 12.dp, end = 12.dp, bottom = 12.dp).size(72.dp).clip(RoundedCornerShape(12.dp)))
        }
    }
}

/** How many files a note has besides its pictures, which are shown. */
@Composable
private fun FileCount(files: Int) {
    if (files > 0) Row(Modifier.padding(start = 8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        Text("$files", color = LocalColors.current.muted, fontSize = 14.sp)
        Glyph(R.drawable.ic_paperclip, stringResource(R.string.files), LocalColors.current.muted, 16.dp)
    }
}

/** The first picture of a note, and how many more it has. */
@Composable
fun Thumbnail(app: AppState, pictures: List<Attachment>, modifier: Modifier) {
    val c = LocalColors.current
    val first = pictures.first()
    val picture by produceState(thumbnails[first.id], first.id, app.store.fetched) {
        if (value == null) value = withContext(reading) { readPicture(app.store.shownFile(first), 480) }?.also { thumbnails.put(first.id, it) }
    }
    Box(modifier.background(c.field), Alignment.Center) {
        val shown = picture
        if (shown != null) Image(remember(shown) { shown.asImageBitmap() }, stringResource(R.string.picture_in_note), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Glyph(R.drawable.ic_image, null, c.muted) // on its way, or its file is not here
        if (pictures.size > 1) Text(
            "+${pictures.size - 1}", Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color.Black.copy(alpha = .6f), RoundedCornerShape(8.dp)).padding(6.dp, 1.dp),
            Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        )
    }
}

private val thumbnails = object : LruCache<String, Bitmap>(48 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
private val reading = Dispatchers.IO.limitedParallelism(2)

@Composable
fun Chip(icon: Int, text: String, tint: Color, back: Color) = Row(Modifier.background(back, RoundedCornerShape(9.dp)).padding(8.dp, 3.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    Glyph(icon, null, tint, 13.dp)
    Text(text, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
