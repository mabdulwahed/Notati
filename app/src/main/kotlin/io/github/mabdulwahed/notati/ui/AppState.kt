package io.github.mabdulwahed.notati.ui

import android.view.ContextThemeWrapper
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.core.content.edit
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.Wish
import io.github.mabdulwahed.notati.data.*
import io.github.mabdulwahed.notati.draw.Tool
import io.github.mabdulwahed.notati.sync.Syncer
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.toggleTask
import io.github.mabdulwahed.notati.text.write
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

enum class Sort(val label: Int, val order: Comparator<Note>) {
    UPDATED(R.string.sort_updated, compareByDescending { it.updatedAt }),
    NEWEST(R.string.sort_newest, compareByDescending { it.createdAt }),
    OLDEST(R.string.sort_oldest, compareBy { it.createdAt }),
    TITLE(R.string.sort_title, compareBy(byName) { it.title.ifBlank { it.text } }),
}

/** The app's language in place of the phone's, for an activity that is just made. */
fun ContextThemeWrapper.speak(english: Boolean) = applyOverrideConfiguration(spoken(english))
/** The same for what is not an activity, only to read its words. */
fun Context.inAppLanguage(english: Boolean): Context = createConfigurationContext(spoken(english))
private fun spoken(english: Boolean) = Configuration().apply { fontScale = 0f; setLocale(Locale.forLanguageTag(if (english) "en" else "ar")) }

enum class Start(val icon: Int, val label: Int) { FOLDERS(R.drawable.ic_folder, R.string.start_folders), ALL(R.drawable.ic_notebook_text, R.string.all_notes), LAST(R.drawable.ic_history, R.string.start_last) }

/** What is chosen on this phone alone. */
class Prefs(private val store: SharedPreferences) {
    /** Null follows the phone. */
    var dark by mutableStateOf(if (store.contains("dark")) store.getBoolean("dark", false) else null)
        private set
    /** The app's language. It is Arabic until English is chosen, also on a phone in English. */
    var english by mutableStateOf(store.getBoolean("english", false))
        private set
    var text by mutableStateOf(TextLook(store.getBoolean("pairedFont", false), store.getInt("arabicSize", 100), store.getInt("englishSize", 100)))
        private set
    var sort by mutableStateOf(Sort.entries.find { it.name == store.getString("sort", null) } ?: Sort.UPDATED)
        private set
    /** Folded folders. */
    var folded by mutableStateOf(store.getStringSet("folded", null).orEmpty().toSet())
        private set
    /** The places shown as a grid. */
    var grids by mutableStateOf(store.getStringSet("grids", null).orEmpty().toSet())
        private set

    /** Labels in the order they were last put on a note, for suggesting them. */
    var recentLabels by mutableStateOf(store.getString("recentLabels", null).orEmpty().split(',').filter { it.isNotEmpty() })
        private set

    /** The inbox is no folder of its own, so what it is called and its icon are kept here. Null is as the app has them. */
    var inboxName by mutableStateOf(store.getString("inboxName", null))
        private set
    var inboxIcon by mutableStateOf(store.getString("inboxIcon", null))
        private set

    /** Whether it was said that Samsung silences apps that are not opened. */
    var toldOfSleep = store.getBoolean("toldOfSleep", false)
        private set
    fun tellOfSleep() { toldOfSleep = true; store.edit { putBoolean("toldOfSleep", true) } }

    /** Large files wait for Wi-Fi. */
    var wifiOnly by mutableStateOf(store.getBoolean("wifiOnly", true))
        private set
    fun chooseWifiOnly(on: Boolean) { wifiOnly = on; store.edit { putBoolean("wifiOnly", on) } }

    /** The page the app starts with. */
    var start by mutableStateOf(Start.entries.find { it.name == store.getString("start", null) } ?: Start.FOLDERS)
        private set
    fun chooseStart(to: Start) { start = to; store.edit { putString("start", to.name) } }
    fun openedNote(id: String) = store.edit { putString("openedNote", id) }
    /** What is under the first page, then that page. */
    fun firstPages(): List<Screen> = listOf(Screen.Home) + when (start) {
        Start.FOLDERS -> emptyList()
        Start.ALL -> listOf(Screen.Notes(Place.All))
        Start.LAST -> listOfNotNull(store.getString("openedNote", null)?.let(Screen::Editor))
    }

    /** Where notes go that are made outside a folder, and what other apps share. Null is the inbox. */
    var newFolder by mutableStateOf(store.getString("newFolder", null))
        private set
    var shareFolder by mutableStateOf(store.getString("shareFolder", null))
        private set
    fun chooseNewFolder(id: String?) { newFolder = id; store.edit { putString("newFolder", id) } }
    fun chooseShareFolder(id: String?) { shareFolder = id; store.edit { putString("shareFolder", id) } }

    /** Files of more megabytes leave the phone when they were not opened for a month and OneDrive has them. 0 keeps all. */
    var keepUnder by mutableIntStateOf(store.getInt("keepUnder", 10))
        private set
    fun chooseKeepUnder(size: Int) { keepUnder = size; store.edit { putInt("keepUnder", size) } }

    /** The lock. After how many minutes away it closes, and the folders that have one of their own. */
    var lockApp by mutableStateOf(store.getBoolean("lockApp", false))
        private set
    var lockAfter by mutableIntStateOf(store.getInt("lockAfter", 1))
        private set
    var lockedFolders by mutableStateOf(store.getStringSet("lockedFolders", null).orEmpty().toSet())
        private set
    fun chooseLockApp(on: Boolean) { lockApp = on; store.edit { putBoolean("lockApp", on) } }
    fun chooseLockAfter(minutes: Int) { lockAfter = minutes; store.edit { putInt("lockAfter", minutes) } }
    fun toggleLocked(id: String) { lockedFolders = lockedFolders.toggled(id); store.edit { putStringSet("lockedFolders", lockedFolders) } }

    // ---- The drawing page: which colour and width each tool had last ----
    var penColor by mutableIntStateOf(store.getInt("penColor", 0))
        private set
    var markerColor by mutableIntStateOf(store.getInt("markerColor", 0))
        private set
    var penWidth by mutableIntStateOf(store.getInt("penWidth", 1))
        private set
    var markerWidth by mutableIntStateOf(store.getInt("markerWidth", 1))
        private set
    var eraserWidth by mutableIntStateOf(store.getInt("eraserWidth", 1))
        private set
    /** Null until it is chosen: it depends on whether the phone has a pen. */
    var fingerDraws by mutableStateOf(if (store.contains("fingerDraws")) store.getBoolean("fingerDraws", false) else null)
        private set
    /** Pulling the pen out of the phone opens a page to draw on. */
    var penOpens by mutableStateOf(store.getBoolean("penOpens", true))
        private set
    fun chooseInk(marker: Boolean, i: Int) { if (marker) markerColor = i else penColor = i; store.edit { putInt(if (marker) "markerColor" else "penColor", i) } }
    fun chooseWidth(tool: Tool, i: Int) {
        val key = when (tool) { Tool.HIGHLIGHTER -> { markerWidth = i; "markerWidth" } Tool.ERASER -> { eraserWidth = i; "eraserWidth" } else -> { penWidth = i; "penWidth" } }
        store.edit { putInt(key, i) }
    }
    fun chooseFinger(on: Boolean) { fingerDraws = on; store.edit { putBoolean("fingerDraws", on) } }
    fun choosePenOpens(on: Boolean) { penOpens = on; store.edit { putBoolean("penOpens", on) } }

    fun nameInbox(name: String) { inboxName = name; store.edit { putString("inboxName", name) } }
    fun chooseInboxIcon(icon: String) { inboxIcon = icon; store.edit { putString("inboxIcon", icon) } }
    fun usedLabel(id: String) { recentLabels = (listOf(id) + (recentLabels - id)).take(20); store.edit { putString("recentLabels", recentLabels.joinToString(",")) } }
    fun chooseDark(on: Boolean?) { dark = on; store.edit { if (on == null) remove("dark") else putBoolean("dark", on) } }
    fun chooseEnglish(on: Boolean) { english = on; store.edit { putBoolean("english", on) } }
    fun chooseText(to: TextLook) { text = to; store.edit { putBoolean("pairedFont", to.paired); putInt("arabicSize", to.arabic); putInt("englishSize", to.english) } }
    fun chooseSort(to: Sort) { sort = to; store.edit { putString("sort", to.name) } }
    fun toggleFolded(id: String) { folded = folded.toggled(id); store.edit { putStringSet("folded", folded) } }
    fun toggleGrid(key: String) { grids = grids.toggled(key); store.edit { putStringSet("grids", grids) } }
}

fun <T> List<T>.toggled(item: T) = if (item in this) this - item else this + item
fun <T> Set<T>.toggled(item: T) = if (item in this) this - item else this + item

/** A set of notes to look at. Its text form is what is kept when Android closes the app. */
sealed interface Place {
    val key: String
    data object All : Place { override val key = "all" }
    data object Inbox : Place { override val key = "inbox" }
    data object Quick : Place { override val key = "quick" }
    data object Todo : Place { override val key = "todo" }
    data object Archive : Place { override val key = "archive" }
    data object Trash : Place { override val key = "trash" }
    data class InFolder(val id: String) : Place { override val key = "folder:$id" }
    data class WithLabel(val id: String) : Place { override val key = "label:$id" }

    companion object {
        fun of(key: String): Place = listOf(All, Inbox, Quick, Todo, Archive, Trash).find { it.key == key }
            ?: if (key.startsWith("label:")) WithLabel(key.substringAfter(':')) else InFolder(key.substringAfter(':'))
    }
}

sealed interface Screen {
    val key: String
    data object Home : Screen { override val key = "home" }
    data object Search : Screen { override val key = "search" }
    data object Settings : Screen { override val key = "settings" }
    data object Files : Screen { override val key = "files" }
    data object Reminders : Screen { override val key = "reminders" }
    data class Notes(val place: Place) : Screen { override val key = "notes/${place.key}" }
    data class Editor(val id: String) : Screen { override val key = "note/$id" }

    companion object {
        fun of(key: String) = when {
            key == "home" -> Home
            key == "search" -> Search
            key == "settings" -> Settings
            key == "files" -> Files
            key == "reminders" -> Reminders
            key.startsWith("notes/") -> Notes(Place.of(key.removePrefix("notes/")))
            else -> Editor(key.removePrefix("note/"))
        }
    }
}

@Stable
class AppState(val context: Context, val store: Store, val prefs: Prefs, val previews: Previews, val pdfs: PdfTexts, val sync: Syncer, val lock: Lock, private val scope: CoroutineScope, stack: List<Screen>) {
    var stack by mutableStateOf(stack)
        private set
    val snackbar = SnackbarHostState()
    /** A note made by a button, stored once something is written in it, and dropped if it is left empty. */
    var fresh by mutableStateOf<Note?>(null)
        private set

    fun open(screen: Screen) {
        if (stack.last() != screen) stack = stack + screen
        if (screen is Screen.Editor) prefs.openedNote(screen.id)
    }
    /** A folder chosen in Settings, or the inbox if it is gone. */
    fun folderFor(id: String?) = id?.takeIf { store.folders.any { f -> f.id == it } }
    fun home() { stack = stack.take(1) }
    /** `from` is the page that asks, which can be on its way out already. */
    fun back(from: Screen = stack.last()) { if (stack.size > 1 && stack.last() == from) stack = stack.dropLast(1) }

    /** The note as it is now, though it may not be stored yet. */
    fun current(id: String) = store.note(id) ?: fresh?.takeIf { it.id == id }
    fun keep(note: Note, touch: Boolean = true) {
        if (store.note(note.id) == null && note.isEmpty) fresh = note else store.save(note, touch)
    }

    /** What the page of a new note does first in place of asking for its title. */
    private var begin: Pair<String, Wish>? = null
    fun begins(id: String) = begin?.takeIf { it.first == id }?.second.also { begin = null }

    /** What a button on the phone's home screen asked for. */
    fun grant(wish: Wish) {
        home()
        newNote(null)
        begin = stack.last().let { (it as Screen.Editor).id to wish }
    }

    fun newNote(place: Place?) {
        if (stack.last() is Screen.Editor) return // a second tap while the page slides in
        val note = Note(
            folderId = when (place) { is Place.InFolder -> place.id; Place.Inbox -> null; else -> folderFor(prefs.newFolder) }, labels = listOfNotNull((place as? Place.WithLabel)?.id), quick = place == Place.Quick,
        )
        fresh = note
        open(Screen.Editor(note.id))
    }

    val inboxIcon get() = prefs.inboxIcon?.let(::folderIcon) ?: R.drawable.ic_inbox
    val inboxName get() = prefs.inboxName ?: context.getString(R.string.inbox)

    /** The folder or label can be gone, as when it was deleted while its notes were open. */
    fun nameOf(place: Place): String? = when (place) {
        Place.All -> context.getString(R.string.all_notes)
        Place.Inbox -> inboxName
        Place.Quick -> context.getString(R.string.quick)
        Place.Todo -> context.getString(R.string.todo)
        Place.Archive -> context.getString(R.string.archive)
        Place.Trash -> context.getString(R.string.trash)
        is Place.InFolder -> store.folders.find { it.id == place.id }?.name
        is Place.WithLabel -> store.labels.find { it.id == place.id }?.name
    }

    /** The folders whose notes are out of sight until they are unlocked. */
    val hidden: Set<String> get() = if (lock.foldersOpen) emptySet() else lock.locked(store.folders)
    /** The notes that may be seen now. */
    val notes: List<Note> get() = hidden.let { h -> if (h.isEmpty()) store.notes else store.notes.filter { it.folderId !in h } }

    /** Does `work` once the locked folders are open, if any is concerned. */
    fun whenOpen(concerned: Boolean = hidden.isNotEmpty(), work: () -> Unit) { if (concerned) lock.openFolders(context as Activity, work) else work() }

    fun notesIn(place: Place): List<Note> {
        val folders = store.folders.mapTo(HashSet()) { it.id }
        return (if (place is Place.InFolder) store.notes else notes).filter { n ->
            when (place) {
                Place.Trash -> n.trashed
                Place.Archive -> !n.trashed && n.archived
                is Place.WithLabel -> !n.trashed && place.id in n.labels
                Place.All -> !n.trashed && !n.archived
                Place.Inbox -> !n.trashed && !n.archived && n.folderId !in folders
                Place.Quick -> !n.trashed && !n.archived && n.quick
                Place.Todo -> !n.trashed && !n.archived && n.hasOpenTask
                is Place.InFolder -> !n.trashed && !n.archived && n.folderId == place.id
            }
        }
    }

    /** How many notes each folder holds, with those of the folders in it. */
    fun folderCounts(): Map<String, Int> {
        val own = notesIn(Place.All).groupingBy { it.folderId }.eachCount()
        val children = childrenOf(store.folders)
        val counts = HashMap<String, Int>()
        fun count(id: String): Int = ((own[id] ?: 0) + children[id].orEmpty().sumOf { count(it.id) }).also { counts[id] = it }
        children[null].orEmpty().forEach { count(it.id) }
        return counts
    }

    // ---- What is done to notes. Each can be undone. ----

    fun countText(n: Int): String = context.resources.getQuantityString(R.plurals.note_count, n, "$n")

    private var showing: Job? = null
    /** Beside the words that are shown now. */
    var sayIcon by mutableStateOf<Int?>(null)
        private set
    fun say(text: String, icon: Int? = null, undo: (() -> Unit)? = null) {
        showing?.cancel()
        sayIcon = icon
        showing = scope.launch {
            val result = snackbar.showSnackbar(text, undo?.let { context.getString(R.string.undo) }, duration = if (undo == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    private fun change(notes: List<Note>, done: Int?, icon: Int? = null, how: (Note) -> Note) {
        store.save(notes.map(how))
        if (done != null) say(context.getString(done, if (notes.size == 1) "" else "${notes.size}").trim(), icon) {
            // Only what was done is undone, not what was written since.
            store.save(notes.mapNotNull { old ->
                store.note(old.id)?.copy(folderId = old.folderId, pinned = old.pinned, archived = old.archived, trashed = old.trashed, trashedAt = old.trashedAt, quick = old.quick)?.let { if (it.body == old.body && it.title == old.title) it.copy(updatedAt = old.updatedAt) else it }
            }, touch = false)
        }
    }

    fun pin(notes: List<Note>, on: Boolean) = change(notes, null) { it.copy(pinned = on, archived = if (on) false else it.archived) }
    fun color(notes: List<Note>, color: String) = change(notes, null) { it.copy(color = color) }
    fun quick(notes: List<Note>, on: Boolean) = change(notes, if (on) R.string.done_quick else R.string.done_not_quick, R.drawable.ic_zap) { it.copy(quick = on) }
    fun move(notes: List<Note>, folderId: String?) = change(notes, R.string.done_move, R.drawable.ic_folder_input) { it.copy(folderId = folderId) }
    fun archive(notes: List<Note>, on: Boolean) = change(notes, if (on) R.string.done_archive else R.string.done_unarchive, if (on) R.drawable.ic_archive else R.drawable.ic_archive_restore) { it.copy(archived = on, pinned = if (on) false else it.pinned) }
    fun trash(notes: List<Note>) = change(notes, R.string.done_trash, R.drawable.ic_trash_2) { it.copy(trashed = true, trashedAt = now(), pinned = false) }
    fun restore(notes: List<Note>) = change(notes, R.string.done_restore, R.drawable.ic_undo_2) { it.copy(trashed = false, trashedAt = null) }

    /** Ticks or clears a task from the list of notes. `note` is as it was shown: if it is another by now, its lines may be too. */
    fun tick(note: Note, task: Task) {
        val now = store.note(note.id)?.takeIf { it.body == note.body } ?: return
        val pictures = now.attachments.filter { it.isPicture }.mapTo(HashSet()) { it.id }
        val new = parseHtml(now.body) { it in pictures }.toggleTask(task.line).write()
        store.save(now.copy(body = new.html, text = new.text))
        // It leaves the page of open tasks with its last one, and could be ticked by mistake.
        if (!task.done) say(context.getString(R.string.done_task), R.drawable.ic_circle_check) {
            store.note(note.id)?.takeIf { it.body == new.html }?.let { store.save(it.copy(body = now.body, text = now.text, updatedAt = now.updatedAt), touch = false) }
        }
    }

    /** Another note with the same in it, but for its reminder. It takes the place of the first on the screen. */
    fun duplicate(note: Note) {
        val copy = note.remind(null).copy(id = newKey(), title = if (note.title.isBlank()) "" else context.getString(R.string.copy_title, note.title), pinned = false, archived = false, createdAt = now())
        store.save(copy)
        if (stack.last() == Screen.Editor(note.id)) { stack = stack.dropLast(1) + Screen.Editor(copy.id); prefs.openedNote(copy.id) }
        say(context.getString(R.string.done_copy), R.drawable.ic_copy)
    }
}
