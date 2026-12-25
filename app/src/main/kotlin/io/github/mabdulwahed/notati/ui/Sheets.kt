package io.github.mabdulwahed.notati.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.*

/** A name, with what else is chosen with it above the button. */
@Composable
private fun NameForm(label: String, action: String, initial: String = "", taken: (String) -> Boolean, onSubmit: (String) -> Unit, content: @Composable ColumnScope.() -> Unit = {}) {
    val c = LocalColors.current
    var name by remember { mutableStateOf(initial) }
    val value = name.trim()
    val exists = value.isNotEmpty() && taken(value)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun submit() { if (value.isNotEmpty() && !exists) onSubmit(value) }
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(label) }, singleLine = true, isError = exists,
            supportingText = if (exists) ({ Text(stringResource(R.string.name_taken)) }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { submit() },
        )
        content()
        Button(::submit, Modifier.fillMaxWidth().height(48.dp), enabled = value.isNotEmpty() && !exists, colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(action, fontSize = 17.sp) }
    }
}

/** Two folders in the same place cannot share a name. */
private fun taken(app: AppState, name: String, parentId: String?, self: String? = null) = app.store.folders.any { it.id != self && it.parentId == parentId && it.name.equals(name, true) }

@Composable
fun NewFolderSheet(app: AppState, parentId: String?, onClose: () -> Unit) = Sheet(stringResource(if (parentId == null) R.string.new_folder else R.string.new_subfolder), onClose) {
    var icon by remember { mutableStateOf("folder") }
    NameForm(stringResource(R.string.folder_name), stringResource(R.string.create), taken = { taken(app, it, parentId) }, onSubmit = {
        app.store.save(Folder(name = it, parentId = parentId, icon = icon))
        if (parentId != null && parentId in app.prefs.folded) app.prefs.toggleFolded(parentId) // show where it went
        onClose()
    }) {
        Text(stringResource(R.string.icon), color = LocalColors.current.muted, fontSize = 15.sp)
        IconGrid(icon) { icon = it }
    }
}

@Composable
private fun IconGrid(chosen: String?, onChoose: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val c = LocalColors.current
    for (row in FOLDER_ICONS.entries.chunked(6)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        for ((name, icon) in row) {
            val on = name == (chosen ?: "folder")
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) c.soft else c.card).then(if (on) Modifier.border(2.dp, c.fill, RoundedCornerShape(14.dp)) else Modifier)
                    .selectable(on, role = Role.RadioButton) { onChoose(name) }, Alignment.Center,
            ) { Glyph(icon, name, if (on) c.accent else c.text) }
        }
    }
}

@Composable
fun ColorDots(colors: Map<String, Pair<Color, Int>>, chosen: String?, onChoose: (String) -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(4.dp), maxItemsInEachRow = if (colors.size > 8) 5 else 8) {
    val c = LocalColors.current
    for ((name, look) in colors) {
        val label = stringResource(look.second)
        Box(Modifier.size(if (colors.size > 8) 48.dp else 40.dp, 48.dp).clip(CircleShape).selectable(name == chosen, role = Role.RadioButton) { onChoose(name) }.semantics { contentDescription = label }, Alignment.Center) {
            if (name == chosen) Box(Modifier.size(40.dp).border(2.5.dp, c.fill, CircleShape))
            Box(Modifier.size(31.dp).background(look.first, CircleShape).border(1.dp, c.muted.copy(alpha = .4f), CircleShape))
        }
    }
}

@Composable
fun NewLabelSheet(app: AppState, onClose: () -> Unit, onMade: (Label) -> Unit = {}) = Sheet(stringResource(R.string.new_label), onClose) {
    var color by remember { mutableStateOf("gray") }
    NameForm(stringResource(R.string.label_name), stringResource(R.string.create), taken = { n -> app.store.labels.any { it.name.equals(n, true) } }, onSubmit = { name -> Label(name = name, color = color).let { app.store.save(it); onMade(it) }; onClose() }) {
        Text(stringResource(R.string.color), color = LocalColors.current.muted, fontSize = 15.sp)
        ColorDots(LABEL_COLORS, color) { color = it }
    }
}

/** The labels of a note: each tap adds one or takes it off, and the sheet stays open for the next. */
@Composable
fun NoteLabelsSheet(app: AppState, chosen: List<String>, onClose: () -> Unit, onToggle: (String) -> Unit) {
    val c = LocalColors.current
    var new by remember { mutableStateOf(app.store.labels.isEmpty()) }
    // In the order of when the sheet was opened, so that no row moves from under the finger.
    val (recent, others) = remember {
        val byId = app.store.labels.associateBy { it.id }
        val recent = app.prefs.recentLabels.mapNotNull { byId[it] }.take(5)
        recent to (app.store.labels - recent.toSet()).sortedWith(compareBy(byName) { it.name })
    }
    if (new) NewLabelSheet(app, onClose) { onToggle(it.id) }
    else Sheet(stringResource(R.string.labels), onClose) {
        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
            for ((title, labels) in listOf(R.string.labels_recent to recent, R.string.labels_other to others)) if (labels.isNotEmpty()) {
                if (recent.isNotEmpty()) Text(stringResource(title), Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), c.muted, fontSize = 14.sp)
                for (l in labels) LabelRow(l, l.id in chosen) { onToggle(l.id) }
            }
            MenuRow(R.drawable.ic_plus, stringResource(R.string.new_label)) { new = true }
        }
    }
}

@Composable
private fun LabelRow(label: Label, on: Boolean, onToggle: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { onToggle() }.heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_tag, null, c.labelText(label.color), 22.dp)
        Text(label.name, Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = if (on) FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (on) Glyph(R.drawable.ic_check, null, c.accent, 22.dp)
    }
}

private enum class Step { MENU, RENAME, LOOK, SUBFOLDER, MOVE, ARRANGE, DELETE }

/** Everything that can be done to a folder. */
@Composable
fun FolderSheet(app: AppState, folder: Folder, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = LocalColors.current
    var step by remember { mutableStateOf(Step.MENU) }
    val siblings = remember { childrenOf(app.store.folders).values.first { list -> list.any { it.id == folder.id } } }
    val room = remember { roomFor(folder, app.store.folders) }
    val up = remember { ancestors(folder.id, app.store.folders).lastOrNull()?.id }
    when (step) {
        Step.SUBFOLDER -> NewFolderSheet(app, folder.id, onClose)
        Step.DELETE -> Confirm(stringResource(R.string.delete_folder, folder.name), stringResource(R.string.delete_folder_hint, app.inboxName), stringResource(R.string.delete), onClose) { app.store.delete(folder) }
        Step.RENAME -> Sheet(stringResource(R.string.rename), onClose) {
            NameForm(stringResource(R.string.folder_name), stringResource(R.string.save), folder.name, { taken(app, it, folder.parentId, folder.id) }, { app.store.save(folder.copy(name = it)); onClose() })
        }
        Step.LOOK -> Sheet(stringResource(R.string.change_icon), onClose) { IconGrid(folder.icon) { app.store.save(folder.copy(icon = it)); onClose() } }
        Step.MOVE -> MoveFolderSheet(app, folder, room, onClose)
        Step.ARRANGE -> Sheet(stringResource(R.string.arrange), onClose) { Arrange(app, siblings) }
        Step.MENU -> Sheet(folder.name, onClose) {
            CardColumn {
                MenuRow(R.drawable.ic_pencil, stringResource(R.string.rename)) { step = Step.RENAME }
                MenuRow(folderIcon(folder.icon), stringResource(R.string.change_icon)) { step = Step.LOOK }
                MenuRow(R.drawable.ic_folder_plus, stringResource(R.string.new_subfolder)) { step = Step.SUBFOLDER }
                if (up != null || room.isNotEmpty()) MenuRow(R.drawable.ic_folder_input, stringResource(R.string.move_to)) { step = Step.MOVE }
                val locked = folder.id in app.prefs.lockedFolders
                // One in a locked folder is locked with it.
                if (locked || folder.id !in app.lock.locked(app.store.folders)) MenuRow(if (locked) R.drawable.ic_lock_open else R.drawable.ic_lock, stringResource(if (locked) R.string.unlock_folder else R.string.lock_folder)) {
                    if (!locked && !context.hasScreenLock()) context.toast(R.string.no_screen_lock)
                    else app.lock.ask(context as Activity, folder.name) { app.lock.lock(folder, !locked); if (!locked) app.lock.close(); context.toast(if (locked) R.string.folder_unlocked else R.string.folder_now_locked) }
                    onClose()
                }
                if (siblings.size > 1) MenuRow(R.drawable.ic_arrow_up_down, stringResource(R.string.arrange)) { step = Step.ARRANGE }
                MenuRow(R.drawable.ic_trash_2, stringResource(R.string.delete), c.red) { step = Step.DELETE }
            }
        }
    }
}

/** The folder goes under another, or stands on its own. Where one of its name already is, it cannot go. */
@Composable
private fun MoveFolderSheet(app: AppState, folder: Folder, room: List<Branch>, onClose: () -> Unit) = Sheet(stringResource(R.string.move_folder, folder.name), onClose) {
    val c = LocalColors.current
    val now = remember { ancestors(folder.id, app.store.folders).lastOrNull()?.id }
    @Composable
    fun Place(icon: Int, name: String, id: String?, depth: Int = 0) {
        val taken = id != now && taken(app, folder.name, id, folder.id)
        PickRow(icon, name, id == now, depth, hint = if (taken) stringResource(R.string.name_taken) else null, enabled = !taken) {
            if (id != now) app.store.move(folder, id)
            if (id != null && id in app.prefs.folded) app.prefs.toggleFolded(id) // show where it went
            onClose()
        }
    }
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
        Place(R.drawable.ic_house, stringResource(R.string.no_parent), null)
        for ((f, depth) in room) Place(folderIcon(f.icon), f.name, f.id, depth)
    }
}

/** The inbox holds every note without a folder, so it cannot be deleted, moved or divided. */
@Composable
fun InboxSheet(app: AppState, onClose: () -> Unit) {
    var step by remember { mutableStateOf(Step.MENU) }
    when (step) {
        Step.RENAME -> Sheet(stringResource(R.string.rename), onClose) {
            NameForm(stringResource(R.string.folder_name), stringResource(R.string.save), app.inboxName, { taken(app, it, null) }, { app.prefs.nameInbox(it); onClose() })
        }
        Step.LOOK -> Sheet(stringResource(R.string.change_icon), onClose) { IconGrid(app.prefs.inboxIcon ?: "") { app.prefs.chooseInboxIcon(it); onClose() } }
        else -> Sheet(app.inboxName, onClose) {
            CardColumn {
                MenuRow(R.drawable.ic_pencil, stringResource(R.string.rename)) { step = Step.RENAME }
                MenuRow(app.inboxIcon, stringResource(R.string.change_icon)) { step = Step.LOOK }
                MenuRow(R.drawable.ic_square_pen, stringResource(R.string.new_note)) { onClose(); app.newNote(Place.Inbox) }
            }
            Text(stringResource(R.string.inbox_hint), Modifier.padding(8.dp, 12.dp, 8.dp, 0.dp), LocalColors.current.muted, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
fun LabelSheet(app: AppState, label: Label, onClose: () -> Unit) {
    val c = LocalColors.current
    var step by remember { mutableStateOf(Step.MENU) }
    when (step) {
        Step.RENAME -> Sheet(stringResource(R.string.rename), onClose) {
            NameForm(stringResource(R.string.label_name), stringResource(R.string.save), label.name, { n -> app.store.labels.any { it.id != label.id && it.name.equals(n, true) } }, { app.store.save(label.copy(name = it)); onClose() })
        }
        Step.LOOK -> Sheet(stringResource(R.string.change_color), onClose) { ColorDots(LABEL_COLORS, label.color) { app.store.save(label.copy(color = it)); onClose() } }
        Step.DELETE -> Confirm(stringResource(R.string.delete_label, label.name), stringResource(R.string.delete_label_hint), stringResource(R.string.delete), onClose) { app.store.delete(label) }
        else -> Sheet(label.name, onClose) {
            CardColumn {
                MenuRow(R.drawable.ic_pencil, stringResource(R.string.rename)) { step = Step.RENAME }
                MenuRow(R.drawable.ic_palette, stringResource(R.string.change_color)) { step = Step.LOOK }
                MenuRow(R.drawable.ic_trash_2, stringResource(R.string.delete), c.red) { step = Step.DELETE }
            }
        }
    }
}

private val ROW = 56.dp

/** The folders of one place, dragged into order by their handles. */
@Composable
private fun Arrange(app: AppState, folders: List<Folder>) {
    val c = LocalColors.current
    val row = with(LocalDensity.current) { ROW.toPx() }
    var order by remember { mutableStateOf(folders) }
    var held by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    fun move(id: String, by: Int) {
        val from = order.indexOfFirst { it.id == id }
        val to = (from + by).coerceIn(order.indices)
        if (to != from) order = order.toMutableList().apply { add(to, removeAt(from)) }
    }
    val (up, down) = stringResource(R.string.move_up) to stringResource(R.string.move_down)
    Text(stringResource(R.string.arrange_hint), Modifier.padding(bottom = 12.dp), c.muted, fontSize = 15.sp)
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
        for (folder in order) key(folder.id) {
            val mine = held == folder.id
            Row(
                Modifier.fillMaxWidth().height(ROW).zIndex(if (mine) 1f else 0f).graphicsLayer { translationY = if (held == folder.id) offset else 0f }
                    .background(if (mine) c.field else c.card).padding(start = 14.dp, end = 4.dp)
                    .semantics { customActions = listOf(CustomAccessibilityAction(up) { move(folder.id, -1); app.store.arrange(order); true }, CustomAccessibilityAction(down) { move(folder.id, 1); app.store.arrange(order); true }) },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                IconTile(folderIcon(folder.icon))
                Text(folder.name, Modifier.weight(1f), c.text, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(48.dp).pointerInput(folder.id) {
                    detectDragGestures(
                        onDragStart = { held = folder.id; offset = 0f },
                        onDragEnd = { held = null; app.store.arrange(order) }, onDragCancel = { held = null; app.store.arrange(order) },
                    ) { change, drag ->
                        change.consume()
                        offset += drag.y
                        val steps = (offset / row + if (offset > 0) .5f else -.5f).toInt()
                        val before = order.indexOfFirst { it.id == folder.id }
                        move(folder.id, steps)
                        offset -= (order.indexOfFirst { it.id == folder.id } - before) * row
                    }
                }, Alignment.Center) { Glyph(R.drawable.ic_grip_vertical, null, c.muted) }
            }
        }
    }
}

/** Where notes go. `now` is where they are, null for the inbox, and `any` adds a row for every folder, as a search needs. */
@Composable
fun FolderPicker(app: AppState, title: String, now: Set<String?>, onClose: () -> Unit, onAny: (() -> Unit)? = null, onChoose: (String?) -> Unit) = Sheet(title, onClose) {
    val c = LocalColors.current
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
        if (onAny != null) PickRow(R.drawable.ic_notebook_text, stringResource(R.string.any), now.isEmpty()) { onAny(); onClose() }
        PickRow(app.inboxIcon, app.inboxName, null in now) { onChoose(null); onClose() }
        for ((folder, depth) in flatten(app.store.folders)) PickRow(folderIcon(folder.icon), folder.name, folder.id in now, depth) { onChoose(folder.id); onClose() }
    }
}

@Composable
fun PickRow(icon: Int?, text: String, on: Boolean, depth: Int = 0, tint: Color = LocalColors.current.accent, hint: String? = null, enabled: Boolean = true, role: Role = Role.RadioButton, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().selectable(on, enabled, role, onClick = onClick).heightIn(min = 52.dp).padding(start = (16 + 24 * minOf(depth, 6)).dp, end = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, null, tint, 22.dp)
        Column(Modifier.weight(1f)) {
            Text(text, color = if (enabled) c.text else c.muted, fontSize = 17.sp, fontWeight = if (on) FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hint != null) Text(hint, color = c.muted, fontSize = 14.sp)
        }
        if (on) Glyph(R.drawable.ic_check, null, c.accent, 22.dp)
    }
}

@Composable
fun ColorPicker(chosen: String?, onClose: () -> Unit, onChoose: (String) -> Unit) = Sheet(stringResource(R.string.note_color), onClose) { NoteColors(chosen) { onChoose(it); onClose() } }

@Composable
fun NoteColors(chosen: String?, onChoose: (String) -> Unit) {
    val c = LocalColors.current
    ColorDots(mapOf("default" to (c.card to R.string.color_default)) + NOTE_COLORS.mapValues { (_, look) -> lerp(c.card, look.first, if (c.dark) .5f else .35f) to look.second }, chosen, onChoose)
}
