package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.text.*

/** Where a shortcut works: everywhere, on the open or chosen notes, or in the text. */
enum class Reach(val title: String) { APP("keys_app"), NOTE("keys_note"), TEXT("keys_text") }

/**
 * What the keys do by one press, beside moving and writing. The list that F1 shows is made of these, and so are the hints on buttons.
 * Signs like the comma are not used, as an Arabic keyboard has letters in their places.
 */
enum class Act(val reach: Reach, val label: String, val key: Key, private val sign: String, val ctrl: Boolean = true, val shift: Boolean = false) {
    NEW(Reach.APP, "new_note", Key.N, "N"), NEW_FOLDER(Reach.APP, "new_folder", Key.N, "N", shift = true), FIND(Reach.APP, "search", Key.F, "F"), GRID(Reach.APP, "keys_grid", Key.G, "G"),
    SIDES(Reach.APP, "keys_sides", Key.F6, "F6", ctrl = false), SYNC(Reach.APP, "sync_now", Key.F5, "F5", ctrl = false), LOCK(Reach.APP, "lock_now", Key.L, "L"), KEYS(Reach.APP, "keys", Key.F1, "F1", ctrl = false),

    WINDOW(Reach.NOTE, "open_window", Key.O, "O", shift = true), LEAVE(Reach.NOTE, "keys_leave", Key.W, "W"), PIN(Reach.NOTE, "keys_pin", Key.P, "P", shift = true), MOVE(Reach.NOTE, "move", Key.M, "M", shift = true),
    LABELS(Reach.NOTE, "labels", Key.L, "L", shift = true), PDF(Reach.NOTE, "save_pdf", Key.P, "P"),

    BOLD(Reach.TEXT, "bold", Key.B, "B"), ITALIC(Reach.TEXT, "italic", Key.I, "I"), UNDERLINE(Reach.TEXT, "underline", Key.U, "U"), HIGHLIGHT(Reach.TEXT, "highlight", Key.H, "H", shift = true), STRIKE(Reach.TEXT, "strike", Key.X, "X", shift = true),
    LARGE(Reach.TEXT, "heading_large", Key.One, "1"), SMALL(Reach.TEXT, "heading_small", Key.Two, "2"), PLAIN(Reach.TEXT, "plain", Key.Zero, "0"),
    TASKS(Reach.TEXT, "tasks", Key.Nine, "9", shift = true), BULLETS(Reach.TEXT, "bullets", Key.Eight, "8", shift = true), NUMBERS(Reach.TEXT, "numbers", Key.Seven, "7", shift = true), QUOTE(Reach.TEXT, "quote", Key.Q, "Q", shift = true),
    CLEAR(Reach.TEXT, "clear_format", Key.Spacebar, "Space"),
    LINK(Reach.TEXT, "link", Key.K, "K"), LINK_NOTE(Reach.TEXT, "link_note", Key.K, "K", shift = true), PICTURE(Reach.TEXT, "add_picture", Key.I, "I", shift = true), FILE(Reach.TEXT, "attach_file", Key.A, "A", shift = true), TABLE(Reach.TEXT, "table", Key.T, "T", shift = true),
    UNDO(Reach.TEXT, "undo", Key.Z, "Z"), REDO(Reach.TEXT, "redo", Key.Y, "Y");

    val keys = (if (ctrl) "Ctrl+" else "") + (if (shift) "Shift+" else "") + sign

    companion object { fun of(key: Key, ctrl: Boolean, shift: Boolean, inText: Boolean) = entries.find { it.key == key && it.ctrl == ctrl && it.shift == shift && (it.reach == Reach.TEXT) == inText } }
}

/** What is only about the text and its looks. The rest is for the page: false. */
fun Editing.act(act: Act): Boolean {
    fun list(kind: ListKind) = change { d, a, b -> d.toggleList(kind, a, b) }
    when (act) {
        Act.UNDO -> undo()
        Act.REDO -> redo()
        Act.BOLD -> toggle(Style.BOLD)
        Act.ITALIC -> toggle(Style.ITALIC)
        Act.UNDERLINE -> toggle(Style.UNDERLINE)
        Act.HIGHLIGHT -> toggle(Style.HIGHLIGHT)
        Act.STRIKE -> toggle(Style.STRIKE)
        Act.LARGE -> change { d, a, b -> d.setHeading(if (state.heading == 1) 0 else 1, a, b) }
        Act.SMALL -> change { d, a, b -> d.setHeading(if (state.heading > 1) 0 else 2, a, b) }
        Act.PLAIN -> change { d, a, b -> d.setHeading(0, a, b) }
        Act.TASKS -> list(ListKind.TASKS)
        Act.BULLETS -> list(ListKind.BULLETS)
        Act.NUMBERS -> list(ListKind.NUMBERS)
        Act.QUOTE -> change { d, a, b -> d.toggleQuote(a, b) }
        Act.CLEAR -> change { d, a, b -> d.clearFormat(a, b) }
        Act.TABLE -> cells.insertTable()
        else -> return false
    }
    return true
}

/** The chosen notes, or the open one. None that are in the trash. */
private fun Desk.meant(): List<Note> { saveOpen(); return many.ifEmpty { listOfNotNull(shown?.let(::current)) }.filter { !it.trashed } }

/** Does what is not about the text. The folders, the list and the search are in the main window, which comes to the front for them. */
fun Desk.act(act: Act): Boolean {
    fun notes(what: Desk.(List<Note>) -> Unit) { if (section == null) meant().let { if (it.isNotEmpty()) what(it) } }
    fun one(what: Desk.(Note) -> Unit) = notes { list -> list.singleOrNull()?.let { what(it) } }
    when (act) {
        Act.NEW -> main.run { newNote(); toFront() }
        Act.NEW_FOLDER -> main.run { askNewFolder(null); toFront() }
        Act.FIND -> main.run { startSearch(); toFront() }
        Act.GRID -> if (alone || section != null || search != null) return false else turnGrid()
        Act.SIDES -> if (alone) return false else if (section == null) keysTo(if (zone == Zone.TEXT || zone == Zone.TITLE || open == null) Zone.LIST else Zone.TEXT)
        Act.SYNC -> sync?.sync()
        Act.LOCK -> if (prefs.lockApp || store.folders.any(lock::isLocked)) { saveOpen(); lock.close() } else main.run { menu = null; section = Part.LOCK; toFront() }
        Act.KEYS -> askKeys()
        Act.WINDOW -> if (alone) return false else one { if (store.note(it.id) != null) pop(it.id) }
        Act.LEAVE -> if (alone) leaveWindow() else return false
        Act.PIN -> notes { pin(it, !it.all { n -> n.pinned }) }
        Act.MOVE -> notes { askFolder(it) }
        Act.LABELS -> notes { askLabels(it) }
        Act.PDF -> one { if (store.note(it.id) != null) savePdf(it) }
        else -> return false
    }
    return true
}

/** The list of all shortcuts. */
fun Desk.askKeys() = ask(Sheet(words.say("keys"), ::closeSheet, width = 560.dp) {
    val c = LocalColors.current
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
        for (reach in Reach.entries) {
            GroupTitle(t(reach.title), modifier = Modifier.padding(horizontal = 10.dp))
            for (act in Act.entries) if (act.reach == reach) KeyRow(t(act.label), act.keys)
            if (reach == Reach.TEXT) { KeyRow(t("paste_text"), "Ctrl+Shift+V"); KeyRow(t("keys_tick"), "Ctrl+Enter") }
            if (reach == Reach.NOTE) KeyRow(t("delete"), "Delete", t("keys_in_list"))
        }
    }
    Words(t("keys_hint"), color = c.muted, size = 13, lines = 3)
})

@Composable
private fun KeyRow(name: String, keys: String, where: String? = null) = Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val c = LocalColors.current
    Words(name); if (where != null) Words(where, color = c.muted, size = 13)
    Spacer(Modifier.weight(1f))
    Box(Modifier.background(c.code, RoundedCornerShape(7.dp)).padding(9.dp, 3.dp)) { Words("\u2066$keys\u2069", size = 13) }
}
