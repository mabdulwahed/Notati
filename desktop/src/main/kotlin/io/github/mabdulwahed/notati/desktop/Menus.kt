package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.mabdulwahed.notati.data.*

// ---- Notes ----

/** What can be done to notes, with the right button and from the button over an open one. */
fun Desk.noteChoices(notes: List<Note>, red: Color, inList: Boolean = true): List<Choice?> {
    val one = notes.singleOrNull()
    if (notes.all { it.trashed }) return listOf(
        Choice("rotate_ccw", words.say("restore")) { restore(notes) },
        null,
        Choice("trash_2", words.say("delete_forever"), if (inList) "Delete" else "", tint = red) { askForever(notes) },
    )
    val (pinned, quick, archived) = Triple(notes.all { it.pinned }, notes.all { it.quick }, notes.all { it.archived })
    return listOfNotNull(
        one?.takeIf { inList }?.let { Choice("folder_open", words.say("open"), "Enter") { show(it.id); keysTo(Zone.TEXT) } },
        one?.takeIf { !alone && store.note(it.id) != null }?.let { Choice("app_window", words.say("open_window"), if (inList) words.say("double_click") else Act.WINDOW.keys) { pop(it.id) } },
        Choice(if (pinned) "pin_off" else "pin", words.say(if (pinned) "unpin" else "pin"), Act.PIN.keys) { pin(notes, !pinned) },
        Choice("zap", words.say(if (quick) "quick_remove" else "quick_add")) { quick(notes, !quick) },
        Choice("tag", words.say("labels"), Act.LABELS.keys) { askLabels(notes) },
        Choice("palette", words.say("note_color")) { askColor(notes) },
        Choice("folder_input", words.say("move"), Act.MOVE.keys) { askFolder(notes) },
        one?.takeIf { store.note(it.id) != null }?.let { Choice("history", words.say("versions")) { askVersions(it) } },
        one?.takeIf { store.note(it.id) != null }?.let { Choice("file_text", words.say("save_pdf"), Act.PDF.keys) { savePdf(it) } },
        one?.let { Choice("copy", words.say("copy_note")) { duplicate(it) } },
        Choice(if (archived) "archive_restore" else "archive", words.say(if (archived) "do_unarchive" else "do_archive")) { archive(notes, !archived) },
    ) + listOf(null, Choice("trash_2", words.say("delete"), if (inList) "Delete" else "", tint = red) { trash(notes) })
}

fun Desk.sortChoices() = Sort.entries.map { s -> Choice(null, words.say(s.label), on = s == prefs.sort) { prefs.sort = s } }

fun Desk.askForever(notes: List<Note>) = confirm(words.say(if (notes.size > 1 && notes.size == this.notes.size) "trash_clear_confirm" else "delete_forever_confirm"), null, words.say("delete_forever")) { deleteForever(notes) }

fun Desk.confirm(title: String, what: String?, action: String, run: () -> Unit) {
    fun done() { closeSheet(); run() }
    ask(Sheet(title, ::done) {
        val c = LocalColors.current
        if (what != null) Words(what, color = c.muted, lines = 5)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            Button(action, Modifier.weight(1f), back = c.red, front = if (c.dark) Color.Black else Color.White, onClick = ::done)
            Button(t("cancel"), Modifier.weight(1f), back = c.field, front = c.text) { closeSheet() }
        }
    })
}

fun Desk.askColor(notes: List<Note>) = ask(Sheet(words.say("note_color")) {
    val c = LocalColors.current
    val now = notes.map { it.color }.distinct().singleOrNull()
    Dots(linkedMapOf("default" to c.card) + NOTE_COLORS.mapValues { (_, color) -> lerp(c.card, color, if (c.dark) .5f else .35f) }, now) { color(notes, it); closeSheet() }
})

@Composable
private fun Dots(colors: Map<String, Color>, chosen: String?, onChoose: (String) -> Unit) = FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(6.dp)) {
    for ((name, color) in colors) Dot(color, name == chosen, t("color_$name")) { onChoose(name) }
}

fun Desk.askFolder(notes: List<Note>) = ask(Sheet(words.say("move")) {
    val now = notes.map { n -> n.folderId?.takeIf { id -> store.folders.any { it.id == id } } }.toSet()
    FolderRows(this@askFolder, now.takeIf { it.size == 1 }.orEmpty()) { move(notes, it); closeSheet() }
})

/** Null is the inbox. */
@Composable
fun FolderRows(desk: Desk, now: Set<String?>, first: (@Composable () -> Unit)? = null, onChoose: (String?) -> Unit) = Rows {
    first?.invoke()
    PickRow(desk.inboxIcon, desk.inboxName, null in now) { onChoose(null) }
    for ((folder, depth) in flatten(desk.store.folders)) PickRow(folderIcon(folder.icon), folder.name, folder.id in now, depth) { onChoose(folder.id) }
}

/** Each press puts a label on the notes or takes it off, and the window stays open for the next. */
fun Desk.askLabels(notes: List<Note>) {
    fun toggle(id: String) = notes.mapNotNull { current(it.id) }.let { now -> label(now, id, now.any { id !in it.labels }) }
    if (store.labels.isEmpty()) return askNewLabel { toggle(it.id) }
    // In the order of when it was opened, so that no row moves from under the mouse.
    val byId = store.labels.associateBy { it.id }
    val recent = prefs.recentLabels.mapNotNull { byId[it] }.take(5)
    val others = (store.labels - recent.toSet()).sortedWith(compareBy(byName) { it.name })
    ask(Sheet(words.say("labels"), ::closeSheet) {
        val c = LocalColors.current
        val now = notes.mapNotNull { current(it.id) }
        Rows {
            for ((title, labels) in listOf("labels_recent" to recent, "labels_other" to others)) if (labels.isNotEmpty()) {
                if (recent.isNotEmpty()) GroupTitle(t(title), modifier = Modifier.padding(horizontal = 10.dp))
                for (l in labels) PickRow("tag", l.name, now.isNotEmpty() && now.all { l.id in it.labels }, tint = c.labelText(l.color)) { toggle(l.id) }
            }
            PickRow("plus", t("new_label"), false) { askNewLabel { toggle(it.id) } }
        }
    })
}

// ---- Names ----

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
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Field(name, { name = it }, label, Modifier.fillMaxWidth(), focus, selectAll = true, onKey = { if (it == Key.Enter || it == Key.NumPadEnter) { submit(); true } else false })
        if (exists) Words(t("name_taken"), color = c.red, size = 14)
        content()
        Button(action, Modifier.fillMaxWidth(), enabled = value.isNotEmpty() && !exists) { submit() } // not ::submit, which counts as the same one with the old name in it
    }
}

/** Two folders in the same place cannot share a name. */
private fun Desk.taken(name: String, parentId: String?, self: String? = null) = store.folders.any { it.id != self && it.parentId == parentId && it.name.equals(name, true) }

fun Desk.askNewFolder(parentId: String?) = ask(Sheet(words.say(if (parentId == null) "new_folder" else "new_subfolder"), writes = true) {
    var icon by remember { mutableStateOf("folder") }
    NameForm(t("folder_name"), t("create"), taken = { taken(it, parentId) }, onSubmit = {
        val folder = Folder(name = it, parentId = parentId, icon = icon)
        store.save(folder)
        if (parentId != null) prefs.folded -= parentId // show where it went
        closeSheet(); go(Place.InFolder(folder.id))
    }) {
        Words(t("icon"), color = LocalColors.current.muted, size = 14)
        Icons(icon) { icon = it }
    }
})

@Composable
private fun Icons(chosen: String?, onChoose: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val c = LocalColors.current
    for (row in FOLDER_ICONS.chunked(8)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
        for (name in row) {
            val on = name == (chosen ?: "folder")
            Box(
                Modifier.weight(1f).height(42.dp).hovered(RoundedCornerShape(12.dp), if (on) c.soft else c.card).then(if (on) Modifier.border(2.dp, c.fill, RoundedCornerShape(12.dp)) else Modifier).press(name) { onChoose(name) },
                Alignment.Center,
            ) { Glyph(folderIcon(name), if (on) c.accent else c.text) }
        }
        repeat(8 - row.size) { Spacer(Modifier.weight(1f)) }
    }
}

fun Desk.askNewLabel(onMade: (Label) -> Unit = {}) = ask(Sheet(words.say("new_label"), writes = true) {
    var color by remember { mutableStateOf("gray") }
    NameForm(t("label_name"), t("create"), taken = { n -> store.labels.any { it.name.equals(n, true) } }, onSubmit = { name -> val l = Label(name = name, color = color); store.save(l); closeSheet(); onMade(l) }) {
        Words(t("color"), color = LocalColors.current.muted, size = 14)
        Dots(LABEL_COLORS, color) { color = it }
    }
})

private fun Desk.askName(label: String, name: String, taken: (String) -> Boolean, onSubmit: (String) -> Unit) =
    ask(Sheet(words.say("rename"), writes = true) { NameForm(t(label), t("save"), name, taken, { onSubmit(it); closeSheet() }) })

// ---- Folders and labels ----

fun Desk.folderChoices(folder: Folder, red: Color): List<Choice?> {
    val siblings = childrenOf(store.folders).values.first { list -> list.any { it.id == folder.id } }
    val room = roomFor(folder, store.folders)
    val up = ancestors(folder.id, store.folders).lastOrNull()?.id
    return listOfNotNull(
        Choice("square_pen", words.say("new_note")) { go(Place.InFolder(folder.id)); newNote() },
        Choice("folder_plus", words.say("new_subfolder")) { askNewFolder(folder.id) },
        Choice("pencil", words.say("rename")) { askName("folder_name", folder.name, { taken(it, folder.parentId, folder.id) }) { store.save(folder.copy(name = it)) } },
        Choice(folderIcon(folder.icon), words.say("change_icon")) { ask(Sheet(words.say("change_icon")) { Icons(folder.icon) { store.save(folder.copy(icon = it)); closeSheet() } }) },
        if (up == null && room.isEmpty()) null else Choice("folder_input", words.say("move_to")) { askParent(folder, room, up) },
        lockChoice(folder),
        if (siblings.size < 2) null else Choice("arrow_up_down", words.say("arrange")) { ask(Sheet(words.say("arrange"), ::closeSheet) { Arrange(this@folderChoices, siblings) }) },
    ) + listOf(null, Choice("trash_2", words.say("delete"), tint = red) {
        confirm(words.say("delete_folder", folder.name), words.say("delete_folder_hint", inboxName), words.say("delete")) { saveOpen(); store.delete(folder) }
    })
}

/** The folder goes under another, or stands on its own. Where one of its name already is, it cannot go. */
private fun Desk.askParent(folder: Folder, room: List<Branch>, now: String?) = ask(Sheet(words.say("move_folder", folder.name)) {
    @Composable
    fun Place(icon: String, name: String, id: String?, depth: Int = 0) {
        val taken = id != now && taken(folder.name, id, folder.id)
        PickRow(icon, name, id == now, depth, hint = if (taken) t("name_taken") else null, enabled = !taken) {
            if (id != now) store.move(folder, id)
            if (id != null) prefs.folded -= id // show where it went
            closeSheet()
        }
    }
    Rows {
        Place("house", t("no_parent"), null)
        for ((f, depth) in room) Place(folderIcon(f.icon), f.name, f.id, depth)
    }
})

/** The inbox holds every note without a folder, so it cannot be deleted, moved or divided. */
fun Desk.inboxChoices(): List<Choice?> = listOf(
    Choice("square_pen", words.say("new_note")) { go(Place.Inbox); newNote() },
    Choice("pencil", words.say("rename")) { askName("folder_name", inboxName, { taken(it, null) }) { prefs.inboxName = it } },
    Choice(inboxIcon, words.say("change_icon")) { ask(Sheet(words.say("change_icon")) { Icons(prefs.inboxIcon ?: "") { prefs.inboxIcon = it; closeSheet() } }) },
)

fun Desk.labelChoices(label: Label, red: Color): List<Choice?> = listOf(
    Choice("pencil", words.say("rename")) { askName("label_name", label.name, { n -> store.labels.any { it.id != label.id && it.name.equals(n, true) } }) { store.save(label.copy(name = it)) } },
    Choice("palette", words.say("change_color")) { ask(Sheet(words.say("change_color")) { Dots(LABEL_COLORS, label.color) { store.save(label.copy(color = it)); closeSheet() } }) },
    null,
    Choice("trash_2", words.say("delete"), tint = red) { confirm(words.say("delete_label", label.name), words.say("delete_label_hint"), words.say("delete")) { saveOpen(); store.delete(label) } },
)

/** The folders of one place, dragged into order by their handles. */
@Composable
private fun Arrange(desk: Desk, folders: List<Folder>) {
    val c = LocalColors.current
    val high = 46.dp
    val row = with(LocalDensity.current) { high.toPx() }
    var order by remember { mutableStateOf(folders) }
    var held by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    Words(t("arrange_hint"), color = c.muted, size = 14)
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(c.card).verticalScroll(rememberScrollState())) {
        for (folder in order) key(folder.id) {
            val mine = held == folder.id
            Row(
                Modifier.fillMaxWidth().height(high).zIndex(if (mine) 1f else 0f).graphicsLayer { translationY = if (held == folder.id) offset else 0f }.background(if (mine) c.field else c.card).padding(horizontal = 14.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Glyph(folderIcon(folder.icon), c.accent)
                Words(folder.name, Modifier.weight(1f))
                Box(Modifier.size(36.dp).pointerHoverIcon(PointerIcon.Hand).pointerInput(folder.id) {
                    fun end() { held = null; desk.store.arrange(order) }
                    detectDragGestures({ held = folder.id; offset = 0f }, ::end, ::end) { change, drag ->
                        change.consume()
                        offset += drag.y
                        val steps = (offset / row + if (offset > 0) .5f else -.5f).toInt()
                        val from = order.indexOfFirst { it.id == folder.id }
                        val to = (from + steps).coerceIn(order.indices)
                        if (to != from) order = order.toMutableList().apply { add(to, removeAt(from)) }
                        offset -= (to - from) * row
                    }
                }, Alignment.Center) { Glyph("grip_vertical", c.muted) }
            }
        }
    }
}

/** Below a button that was placed there. */
fun Desk.menuUnder(at: IntOffset, rows: List<Choice?>) { menu = Menu(at, rows, under = true) }
