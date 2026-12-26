package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.text.NOTE_LINK
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.toggleTask
import io.github.mabdulwahed.notati.text.withoutPicture
import io.github.mabdulwahed.notati.text.write
import io.github.mabdulwahed.notati.sync.Syncer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/** A row of a menu, or a line between two with a null in its place. */
class Choice(val icon: String?, val name: String, val keys: String = "", val on: Boolean = false, val enabled: Boolean = true, val tint: Color? = null, val run: () -> Unit)
/** `under` puts it below a button in place of beside the mouse. */
class Menu(val at: IntOffset, val rows: List<Choice?>, val under: Boolean = false)
/** A window over the page. `onEnter` is for one without a field to write in, which has the Enter key itself. */
class Sheet(val title: String, val onEnter: (() -> Unit)? = null, val writes: Boolean = false, val width: Dp = 420.dp, val content: @Composable ColumnScope.() -> Unit)
/** `undo` is what its button does, which can also be something else than undoing. */
class Said(val text: String, val icon: String?, val undo: (() -> Unit)?, val button: Pair<String, String> = "undo_2" to "undo")
enum class Zone { LIST, SEARCH, TITLE, TEXT }
enum class Part(val icon: String, val title: String) { ACCOUNT("circle_user", "account"), LOOK("sun", "appearance"), FONT("type", "font_and_size"), START("folder", "start_and_folders"), LOCK("lock", "lock"), STORAGE("hard_drive", "storage"), BACKUP("save", "backup"), ABOUT("notebook_text", "about") }

/** What is searched for. An empty folder is the inbox. */
data class Search(val query: String = "", val folder: String? = null, val label: String? = null, val pictures: Boolean = false) {
    val isEmpty get() = searchWords(query).isEmpty() && folder == null && label == null && !pictures
}

/** The phone's order of names: numbers, then Arabic, then Latin letters. Java's own is another. */
private val nameOrder by lazy { com.ibm.icu.text.Collator.getInstance(Locale.forLanguageTag("ar")) }

/** What is on the window, and what the person does to the notes. One with an `owner` is the window of a single note that was opened from there. */
@Stable
class Desk(val store: Store, val prefs: Prefs, val clip: Clip, private val scope: CoroutineScope, private val owner: Desk? = null, val sync: Syncer? = owner?.sync, val io: CoroutineDispatcher = owner?.io ?: Dispatchers.IO, val lock: Lock = owner?.lock ?: Lock(prefs), updated: Updates? = null) {
    init { collator = nameOrder }
    /** The desk of the main window. */
    val main get() = owner ?: this
    val updates: Updates = updated ?: owner?.updates ?: Updates(prefs, io)
    /** What is open in other programs. */
    val lent: Lent = owner?.lent ?: Lent(store)
    /** The windows of Windows itself, over the one that this is on. */
    var picker = Picker()
    /** The window that this is on, for what lies over it. */
    var window: () -> Long = { 0 }
    fun work(what: suspend CoroutineScope.() -> Unit) { scope.launch(block = what) }
    val words get() = Tongue.of(prefs.english)
    val pictures: Pictures = owner?.pictures ?: Pictures(1600, 30)
    val thumbs: Pictures = owner?.thumbs ?: Pictures(480, 300)

    // ---- What others say of notes ----

    /** Reads a page on the web. Tests put another in its place. */
    var loadPage: (String, Int) -> Loaded = { url, limit -> download(url, limit, BROWSER) }
    val previews: Previews = owner?.previews ?: Previews(File(store.folder, "links"), scope, ::shrinkPicture) { url, limit -> loadPage(url, limit) }
    val titles: LinkTitles = owner?.titles ?: LinkTitles(store, previews, prefs.untitled, scope, ::saveNote) { link, page -> words.titleOf(link, page) }
    val names get() = Names(words.say("untitled"), words.say("locked_note"))
    fun named(note: Note) = names.named(store, note, hidden)

    /** The folders whose notes are out of sight until they are unlocked. */
    val hidden: Set<String> by derivedStateOf { if (lock.foldersOpen) emptySet() else within(prefs.lockedFolders, store.folders) }
    /** The notes that may be seen now. */
    val visible: List<Note> by derivedStateOf { hidden.let { h -> if (h.isEmpty()) store.notes else store.notes.filter { it.folderId !in h } } }
    /** The page is of a folder that is locked now. */
    val lockedPlace get() = search == null && (place as? Place.InFolder)?.id in hidden
    /** Closes the notes that were locked while they were open. */
    fun hideLocked() {
        owner?.let { return it.hideLocked() }
        if (hidden.isEmpty()) return
        fun isHidden(id: String?) = id?.let(::current)?.folderId in hidden
        windows.filter { w -> w.open?.let { w.current(it.id) }?.folderId in hidden }.forEach { windows.remove(it); it.close() }
        chosen = chosen.filterNotTo(HashSet(), ::isHidden)
        if (isHidden(shown)) { close(); if (!lockedPlace && search == null) openFirst() }
    }
    /** What lies over the page may be of a note that is locked now. */
    fun closeOver() { saveOpen(); for (d in all) { d.menu = null; d.sheet = null } }

    var place by mutableStateOf<Place>(Place.All)
        private set
    /** The page of settings, if it is open. */
    var section by mutableStateOf<Part?>(null)
    var search by mutableStateOf<Search?>(null)
    var open by mutableStateOf<Open?>(null)
        private set
    /** More notes than the open one, to do something to all of them. */
    var chosen by mutableStateOf(emptySet<String>())
        private set
    private var from: String? = null // where a choice with Shift starts

    var menu by mutableStateOf<Menu?>(null)
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    fun ask(new: Sheet) { menu = null; sheet = new }
    fun closeSheet() { sheet = null; refocus() }

    // ---- Notes in windows of their own ----

    /** A note is open once: here or in its window, so that no two of them write over each other. */
    val windows = mutableStateListOf<Desk>()
    val alone get() = owner != null
    /** The note chosen here that is open in its own window. */
    var away by mutableStateOf<String?>(null)
        private set
    /** The note that the page is about, wherever it is open. */
    val shown get() = open?.id ?: away
    /** Goes up each time the window is to come before the others. */
    var front by mutableIntStateOf(0)
        private set
    fun toFront() { front++ }
    private val all get() = (owner ?: this).let { it.windows + it }
    fun saveOpen() = all.forEach { it.open?.save() }
    /** Stores what was just written in a note, before syncing looks at it. */
    fun saveNote(id: String) = all.forEach { d -> d.open?.takeIf { it.id == id }?.save() }
    /** Shows what syncing did to the open note. */
    fun follow() {
        val here = open ?: return
        if (current(here.id) != null) return here.follow()
        if (alone) return leaveWindow()
        close()
        if (search == null) openFirst()
    }
    private fun windowOf(id: String) = windows.find { it.open?.id == id }

    /** Gives a note a window of its own, with its cursor and what can be undone. */
    fun pop(id: String) {
        owner?.let { return it.pop(id) }
        windowOf(id)?.let { return it.toFront() }
        menu = null; chosen = emptySet()
        if (store.note(id)?.folderId in hidden) return whenOpen(true) { pop(id) }
        val here = open?.takeIf { it.id == id }?.also { it.save() }
        val note = store.note(id)?.takeIf { !it.trashed } ?: return
        val window = Desk(store, prefs, clip, scope, this).apply { zone = Zone.TEXT }
        window.open = here?.also { open = null; fresh = null; it.desk = window } ?: Open(window, note)
        if (here != null || away == id) away = id.takeIf { !grid || search != null }
        windows += window
    }
    fun popShown() { away?.let { windowOf(it)?.toFront() } }
    /** Closes the window of a note, which comes back here if it is still the chosen one. */
    fun unpop(window: Desk) {
        if (!windows.remove(window)) return
        val was = window.open ?: return
        if (away == was.id) { was.save(); window.open = null; away = null; was.desk = this; open = was; keysTo(Zone.LIST) } else window.close()
    }
    fun unpopShown() { away?.let(::windowOf)?.let(::unpop) }
    fun leaveWindow() { owner?.unpop(this) }
    fun closeAll() { windows.toList().forEach { windows.remove(it); it.close() }; close() }

    /** The last note that was clicked by itself, for the second click of a double one. */
    var clicked: String? = null

    // ---- Where the keys go ----

    val listKeys = FocusRequester()
    val searchKeys = FocusRequester()
    val titleKeys = FocusRequester()
    val textKeys = FocusRequester()
    /** Goes up each time the keys are to go to the zone, once it is on the window. */
    var wanted by mutableIntStateOf(0)
        private set
    var zone = Zone.LIST
        set(to) { field = to; sync?.writing = to == Zone.TITLE || to == Zone.TEXT }
    fun keysTo(to: Zone) { zone = to; wanted++ }
    fun refocus() = keysTo(zone)

    // ---- Notes on the window ----

    /** A note made by a button, stored once something is written in it. */
    private var fresh by mutableStateOf<Note?>(null)
    fun current(id: String) = store.note(id) ?: fresh?.takeIf { it.id == id }
    fun keep(note: Note, touch: Boolean = true) { if (store.note(note.id) == null && note.isEmpty) fresh = note else { store.save(note, touch); if (fresh?.id == note.id) fresh = null } }

    val grid get() = owner == null && place.key in prefs.grids
    fun turnGrid() { prefs.grids = prefs.grids.toggled(place.key); go(place) }
    /** Pinned ones first, but not where notes are only gathered. */
    val notes: List<Note> by derivedStateOf {
        val all = visible.inPlace(place, store.folders).sortedWith(prefs.sort.order)
        if (gathered) all else all.sortedBy { !it.pinned }
    }
    val gathered get() = place == Place.Archive || place == Place.Trash
    val counts by derivedStateOf { countByFolder(visible.inPlace(Place.All, store.folders), store.folders) }
    fun count(place: Place) = visible.inPlace(place, store.folders).size

    private val normalized = Normalized()
    val found: List<Note> by derivedStateOf { search?.let { if (it.isEmpty) emptyList() else find(it) }.orEmpty() }
    private fun find(s: Search): List<Note> {
        val asked = searchWords(s.query)
        val folders = store.folders.associate { it.id to normalize(it.name) }
        val labels = store.labels.associate { it.id to normalize(it.name) }
        val inbox = normalize(inboxName)
        return visible.filter { n ->
            !n.trashed && (s.label == null || s.label in n.labels) && (s.folder == null || if (s.folder == "") n.folderId !in folders else n.folderId == s.folder) && (!s.pictures || n.attachments.any { it.isPicture }) &&
                asked.all { w -> w in normalized.of(n, ::named) || n.labels.any { w in labels[it].orEmpty() } || w in (folders[n.folderId] ?: inbox) }
        }.sortedWith(prefs.sort.order)
    }
    /** What the list has now. */
    val listed get() = if (search != null) found else notes

    val inboxName get() = prefs.inboxName ?: words.say("inbox")
    val inboxIcon get() = prefs.inboxIcon?.let(::folderIcon) ?: "inbox"
    fun nameOf(place: Place): String = when (place) {
        Place.All -> words.say("all_notes"); Place.Inbox -> inboxName; Place.Quick -> words.say("quick"); Place.Todo -> words.say("todo")
        Place.Archive -> words.say("archive"); Place.Trash -> words.say("trash")
        is Place.InFolder -> store.folders.find { it.id == place.id }?.name.orEmpty()
        is Place.WithLabel -> store.labels.find { it.id == place.id }?.name.orEmpty()
    }

    fun start() {
        val last = prefs.openedNote?.takeIf { prefs.start == Start.LAST }?.let(store::note)?.takeIf { !it.trashed && it.folderId !in hidden }
        if (last != null) { if (last.archived) place = Place.Archive; show(last.id) } else openFirst()
        keysTo(Zone.LIST)
    }

    fun go(to: Place) {
        section = null; search = null; menu = null; chosen = emptySet()
        place = to
        if (notes.none { it.id == shown } || grid) openFirst()
        keysTo(Zone.LIST)
    }
    /** The folder or label of the page can be deleted while it is shown. */
    fun leaveMissing() {
        val gone = when (val p = place) { is Place.InFolder -> store.folders.none { it.id == p.id }; is Place.WithLabel -> store.labels.none { it.id == p.id }; else -> false }
        if (gone) go(Place.All)
    }

    /** In a list the first note is open beside it. A grid has the page to itself until one is chosen. */
    private fun openFirst() { if (grid) close() else notes.firstOrNull().let { if (it == null) close() else show(it.id) } }

    fun show(id: String) {
        if (shown == id) { chosen = emptySet(); from = id; return }
        val note = store.note(id) ?: return
        if (note.folderId in hidden) return whenOpen(true) { show(id) }
        chosen = emptySet(); from = id
        close()
        val window = windowOf(id)
        if (window == null) open = Open(this, note) else if (grid && search == null) window.toFront() else away = id
        prefs.openedNote = id
    }
    fun close() { away = null; val was = open ?: return; open = null; was.close(); fresh = null }

    fun newNote() {
        section = null; search = null; menu = null
        if (gathered) go(Place.All)
        val at = place
        val folder = when (at) { is Place.InFolder -> at.id; Place.Inbox -> null; else -> prefs.newFolder?.takeIf { id -> store.folders.any { it.id == id } } }
        if (folder in hidden) return whenOpen(true) { newNote() }
        close()
        val note = Note(
            folderId = folder,
            labels = listOfNotNull((at as? Place.WithLabel)?.id), quick = at == Place.Quick, deviceId = prefs.deviceId,
        )
        fresh = note; chosen = emptySet(); from = note.id
        open = Open(this, note, isNew = true)
        keysTo(Zone.TITLE)
    }

    /** A click on a note of the list. */
    fun click(id: String, ctrl: Boolean, shift: Boolean) {
        menu = null
        val list = listed.map { it.id }
        when {
            shift && from in list -> { val (a, b) = list.indexOf(from) to list.indexOf(id); chosen = list.subList(minOf(a, b), maxOf(a, b) + 1).toSet() }
            ctrl -> { chosen = chosen.ifEmpty { setOfNotNull(shown?.takeIf { it in list }) }.let { if (id in it) it - id else it + id }; from = id }
            else -> { show(id); clicked = id }
        }
        keysTo(Zone.LIST)
    }
    fun choose(ids: Set<String>) { chosen = ids }
    /** Only what is listed, so that nothing out of sight is ever changed. */
    val many: List<Note> get() = listed.filter { it.id in chosen }

    // ---- What is done to notes. Each can be undone. ----

    var said by mutableStateOf<Said?>(null)
        private set
    private var showing: Job? = null
    fun say(text: String, icon: String? = null, button: Pair<String, String> = "undo_2" to "undo", undo: (() -> Unit)? = null) {
        showing?.cancel()
        val new = Said(text, icon, undo, button).also { said = it }
        showing = scope.launch { delay(if (undo == null) 4000 else 8000); if (said === new) said = null }
    }
    fun unsay() { said = null }
    fun undoSaid() { val undo = said?.undo; said = null; undo?.invoke() }

    /** Does something to notes that may leave the page with it. What was open there is followed by the note after it. */
    private fun leaving(work: () -> Unit) {
        owner?.let { return it.leaving(work) }
        saveOpen()
        val before = listed.map { it.id }
        val was = shown
        work()
        chosen = emptySet()
        val left = listed.map { it.id }.toSet()
        if (was != null && was !in left && was in before) {
            val at = before.indexOf(was)
            val next = (before.drop(at) + before.take(at).reversed()).firstOrNull { it in left }
            if (next == null) close() else show(next)
            keysTo(Zone.LIST)
        }
        windows.filter { w -> w.open?.id?.let(store::note)?.trashed != false }.forEach(::unpop)
    }

    /** Takes a file out of a note, wherever that is open, and deletes it unless another note has it too. */
    fun removeFile(note: Note, att: Attachment) {
        saveOpen()
        val now = store.note(note.id) ?: return
        val doc = parseHtml(now.body) { id -> now.attachments.any { it.id == id && it.isPicture } }
        val left = now.copy(attachments = now.attachments.filter { it.id != att.id })
        store.rewrite(if (att.isPicture && doc.lines.any { it.attachment == att.id }) doc.withoutPicture(att.id).write().let { left.copy(body = it.html, text = it.text) } else left)
        store.deleteFiles(listOf(att))
        follow(); windows.toList().forEach { it.follow() }
    }

    private fun change(notes: List<Note>, done: String?, icon: String? = null, how: (Note) -> Note) = leaving {
        val now = notes.mapNotNull { store.note(it.id) } // with what was just written
        val new = fresh?.takeIf { f -> notes.any { it.id == f.id } && store.note(f.id) == null }?.let(how)
        if (new != null) { if (new.trashed) close() else fresh = new }
        if (now.isEmpty()) return@leaving
        store.save(now.map(how))
        if (done != null) say(words.say(done, if (now.size == 1) "" else "${now.size}").trim(), icon) {
            // Only what was done is undone, not what was written since.
            store.save(now.mapNotNull { old ->
                store.note(old.id)?.copy(folderId = old.folderId, pinned = old.pinned, archived = old.archived, trashed = old.trashed, trashedAt = old.trashedAt, quick = old.quick)?.let { if (it.body == old.body && it.title == old.title) it.copy(updatedAt = old.updatedAt) else it }
            }, touch = false)
            open?.let { o -> if (now.any { it.id == o.id }) reopen() }
        }
    }
    /** Shows the open note anew, as one from the trash can be written in once it is back. */
    private fun reopen() { val id = open?.id ?: return; close(); show(id) }

    fun pin(notes: List<Note>, on: Boolean) = change(notes, null) { it.copy(pinned = on, archived = if (on) false else it.archived) }
    fun color(notes: List<Note>, color: String) = change(notes, null) { it.copy(color = color) }
    fun quick(notes: List<Note>, on: Boolean) = change(notes, if (on) "done_quick" else "done_not_quick", "zap") { it.copy(quick = on) }
    fun move(notes: List<Note>, folderId: String?) = change(notes, "done_move", "folder_input") { it.copy(folderId = folderId) }
    fun archive(notes: List<Note>, on: Boolean) = change(notes, if (on) "done_archive" else "done_unarchive", if (on) "archive" else "archive_restore") { it.copy(archived = on, pinned = if (on) false else it.pinned) }
    fun trash(notes: List<Note>): Unit = owner?.trash(notes) ?: change(notes, "done_trash", "trash_2") { it.copy(trashed = true, trashedAt = now(), pinned = false) }
    fun restore(notes: List<Note>) = change(notes, "done_restore", "undo_2") { it.copy(trashed = false, trashedAt = null) }
    fun deleteForever(notes: List<Note>) = leaving { store.deleteForever(notes) }

    fun label(notes: List<Note>, id: String, on: Boolean) {
        saveOpen()
        store.save(notes.mapNotNull { store.note(it.id) }.filter { (id in it.labels) != on }.map { it.copy(labels = if (on) it.labels + id else it.labels - id) })
        // One that is not stored yet keeps them until it is.
        fresh?.let { f -> if (notes.any { it.id == f.id } && store.note(f.id) == null) fresh = f.copy(labels = if (on) (f.labels + id).distinct() else f.labels - id) }
        if (on) prefs.usedLabel(id)
    }

    /** Another note with the same in it, but for its reminder. */
    fun duplicate(note: Note) {
        saveOpen()
        val now = store.note(note.id) ?: return
        val copy = now.remind(null).copy(id = newKey(), title = if (now.title.isBlank()) "" else words.say("copy_title", now.title), pinned = false, archived = false, createdAt = now())
        store.save(copy)
        if (!alone && (!grid || open != null)) show(copy.id)
        say(words.say("done_copy"), "copy")
    }

    /** Ticks or clears a task from the list of notes. `note` is as it was shown: if it is another by now, its lines may be too. */
    fun tick(note: Note, task: Task) {
        val here = all.firstNotNullOfOrNull { d -> d.open?.takeIf { it.id == note.id } }
        here?.save()
        val now = store.note(note.id)?.takeIf { it.body == note.body } ?: return
        if (here != null) here.editing.doc.let { d ->
            if (task.line !in d.lines.indices || d.textOf(task.line).trim() != task.text) return
            here.editing.changeInPlace { it.toggleTask(task.line) }; here.save()
        } else {
            val pictures = now.attachments.filter { it.isPicture }.mapTo(HashSet()) { it.id }
            val new = parseHtml(now.body) { it in pictures }.toggleTask(task.line).write()
            store.save(now.copy(body = new.html, text = new.text))
        }
        val after = store.note(note.id) ?: return
        // It leaves the page of open tasks with its last one, and could be ticked by mistake.
        if (!task.done) say(words.say("done_task"), "circle_check") {
            saveOpen()
            store.note(note.id)?.takeIf { it.body == after.body }?.let {
                store.save(it.copy(body = now.body, text = now.text, updatedAt = now.updatedAt), touch = false)
                all.find { it.open?.id == note.id }?.reopen()
            }
        }
    }

    // ---- Keys that do the same everywhere ----

    /** Whether the key was for the app and not for what has the cursor. */
    fun onKey(e: KeyEvent): Boolean {
        val down = e.type == KeyEventType.KeyDown
        if (!lock.appOpen) { if (down && (e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.Spacebar)) openApp(); return !e.isAltPressed }
        sheet?.let { s ->
            if (down && e.key == Key.Escape) { closeSheet(); return true }
            if (s.writes) return false
            if (down && (e.key == Key.Enter || e.key == Key.NumPadEnter)) s.onEnter?.invoke()
            return true
        }
        if (!down) return false
        if (menu != null && e.key == Key.Escape) { menu = null; return true }
        if (e.isAltPressed) return false
        return Act.of(e.key, e.isCtrlPressed, e.isShiftPressed, inText = false)?.let(::act) ?: false
    }
    fun startSearch() { section = null; chosen = emptySet(); if (search == null) search = Search(); keysTo(Zone.SEARCH) }
    fun endSearch() { search = null; chosen = emptySet(); if (!grid && shown == null) openFirst(); if (grid) close(); keysTo(Zone.LIST) }

    /** The keys while the list has them. */
    fun onListKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || section != null) return false
        if (lockedPlace) { if (e.key == Key.Enter || e.key == Key.NumPadEnter) whenOpen(true) {}; return false }
        val list = listed
        fun step(by: Int): Boolean {
            if (list.isEmpty()) return true
            val at = list.indexOfFirst { it.id == (from ?: shown) }
            val to = list[(if (at < 0) 0 else at + by).coerceIn(list.indices)].id
            if (grid && open == null && search == null) { chosen = setOf(to); from = to } else show(to)
            return true
        }
        val these = many.ifEmpty { list.filter { it.id == shown } }
        when (e.key) {
            Key.DirectionDown -> return step(1)
            Key.DirectionUp -> return step(-1)
            Key.DirectionLeft -> return if (grid) step(if (words.rtl) 1 else -1) else false
            Key.DirectionRight -> return if (grid) step(if (words.rtl) -1 else 1) else false
            Key.Enter, Key.NumPadEnter -> { these.singleOrNull()?.let { show(it.id); if (away == it.id) popShown() else keysTo(Zone.TEXT) }; return true }
            Key.Delete -> { if (these.isNotEmpty()) { if (these.all { it.trashed }) askForever(these) else trash(these.filter { !it.trashed }) }; return true }
            Key.A -> if (e.isCtrlPressed) { chosen = list.map { it.id }.toSet(); return true }
            Key.Escape -> if (chosen.isNotEmpty()) { chosen = emptySet(); return true } else if (search != null) { endSearch(); return true } else if (grid && open != null) { close(); return true }
        }
        return false
    }
}

/** Normalising a long note takes time, so the result is kept for as long as the note stays the same. One with the names of others in it is read anew. */
private class Normalized {
    private val kept = HashMap<String, Pair<Note, String>>()
    private fun read(note: Note) = normalize("${note.title}\n${note.text}\n${note.attachments.joinToString("\n") { it.name }}")
    fun of(note: Note, named: (Note) -> Note) = if (NOTE_LINK in note.body) read(named(note)) else kept[note.id]?.takeIf { it.first === note }?.second ?: read(note).also { kept[note.id] = note to it }
}
