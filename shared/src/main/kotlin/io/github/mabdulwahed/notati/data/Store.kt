package io.github.mabdulwahed.notati.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Store")

/** What the store keeps in its database. Called on the store's own thread, one after another. */
interface Records {
    fun noteIds(): List<String>
    fun note(id: String): Note?
    fun put(notes: List<Note>)
    fun deleteNotes(ids: List<String>)

    fun folders(): List<Folder>
    fun putFolders(folders: List<Folder>)
    fun deleteFolder(id: String)

    fun labels(): List<Label>
    fun putLabels(labels: List<Label>)
    fun deleteLabel(id: String)

    /** Newest first. */
    fun versionIds(noteId: String): List<String>
    fun versions(noteId: String): List<Version>
    fun lastVersionAt(noteId: String): String?
    fun hasVersion(noteId: String, title: String, body: String): Boolean
    /** Whether an earlier text has this in it. */
    fun inVersions(part: String): Boolean
    fun add(version: Version)
    fun deleteVersions(ids: List<String>)
    fun deleteVersionsOf(noteIds: List<String>)

    fun gone(): List<String>
    fun putGone(ids: List<Gone>)
    fun dropGone(ids: List<String>)
}

/** The database: Room's on Android, and SQLite itself on Windows. */
interface Shelf {
    fun records(): Records
    /** Does all of the work or nothing of it. */
    fun together(work: () -> Unit)
}

const val TRASH_DAYS = 30L
const val MAX_VERSIONS = 50
/** The names of devices are none for a file there, and dots and spaces at the end are left out. */
private fun onWindows(name: String) = name.trimEnd('.', ' ').let { if (Regex("(CON|PRN|AUX|NUL|COM\\d|LPT\\d)(\\..*)?", RegexOption.IGNORE_CASE).matches(it)) "_$it" else it }

/**
 * Every note, folder and label, in memory for the screens and in the database for good. Changes show at once; one thread writes them,
 * in the order they were made. Called on the main thread.
 */
class Store(private val database: Shelf, val folder: File, private val deviceId: String, private val main: (() -> Unit) -> Unit) {
    var notes by mutableStateOf<List<Note>>(emptyList())
        private set
    var folders by mutableStateOf<List<Folder>>(emptyList())
        private set
    var labels by mutableStateOf<List<Label>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    /** Whether something could not be written, as when the phone is full. */
    var failed by mutableStateOf(false)

    /** Counts how often a note was replaced by the one from OneDrive, for the page where it is open. */
    val arrivals = mutableStateMapOf<String, Int>()
    /** Counts the files that came from OneDrive, so that what shows them looks again. */
    var fetched by mutableIntStateOf(0)

    private val writer = Executors.newSingleThreadExecutor()
    val records get() = database.records()

    /** `report` is off for work whose own screen says how it went. */
    fun <T> write(report: Boolean = true, work: () -> T): Deferred<T> {
        val done = CompletableDeferred<T>()
        writer.execute {
            try { done.complete(work()) } catch (e: Exception) {
                log.log(Level.SEVERE, "a change was not saved", e)
                if (report) main { failed = true }
                done.completeExceptionally(e)
            }
        }
        return done
    }

    /** Whether something on the screens is not in the database, because writing it failed. */
    @Volatile private var unsaved = false

    /** Writes a change of notes, folders or labels, all of it or nothing. */
    private fun keep(work: () -> Unit) = write { try { database.together(work) } catch (e: Exception) { unsaved = true; throw e } }

    /** Another try for what could not be written, as the phone may have room again. */
    suspend fun retry() { if (unsaved) try { secure() } catch (e: CancellationException) { throw e } catch (e: Exception) { log.log(Level.INFO, "still not saved", e) } }

    /** Returns once everything is in the database, after another try for what failed before. Fails if that can't be written either. */
    suspend fun secure() {
        written()
        if (!unsaved) return
        val (n, f, l) = Triple(notes, folders, labels)
        val g = gone.toList()
        write(report = false) {
            database.together { records.put(n); records.putFolders(f); records.putLabels(l); records.deleteNotes(g); g.forEach { records.deleteFolder(it); records.deleteLabel(it) }; records.putGone(g.map(::Gone)) }
            unsaved = false
        }.await()
    }

    /** The ids of what was deleted here for good, until OneDrive has heard of it. */
    var gone: Set<String> = emptySet()
        private set
    fun forgetGone(ids: Set<String>) { if (ids.isEmpty()) return; gone = gone - ids; write { records.dropGone(ids.toList()) } }

    private val emptiedMark = File(folder, "emptied")
    /** Whether the database was found empty without anything having been deleted. Android removes a damaged one and starts a new one. */
    var emptied: Boolean
        get() = emptiedMark.exists()
        set(to) { if (to) emptiedMark.createNewFile() else emptiedMark.delete() }

    /** The database could not be opened, so nothing can be shown. */
    var unopened by mutableStateOf(false)
        private set
    /** Whether some notes could not be read. They are left as they are. */
    var unread by mutableStateOf(false)
    private var first: () -> List<Note> = { emptyList() }

    /** `first` makes the notes of an app that was never opened before. */
    fun load(first: () -> List<Note>): Deferred<Unit> { this.first = first; return load() }

    fun load() = write(report = false) { try { read() } catch (e: Exception) { main { unopened = true }; throw e } }

    private fun read() {
        val fresh = !File(folder, "opened").exists()
        if (fresh) {
            records.put(first())
            File(folder, "opened").createNewFile()
        }
        // Read one by one, because Android hands over at most 2 MB of a query at a time, and one long note can fill much of that.
        val ids = records.noteIds()
        val read = ids.map { id -> runCatching { records.note(id) }.onFailure { log.log(Level.SEVERE, "a note can't be read", it) } }
        val (n, f, l) = Triple(read.mapNotNull { it.getOrNull() }, records.folders(), records.labels())
        val g = records.gone().toSet()
        if (read.none { it.isFailure }) runCatching { dropKept(n) }
        if (!fresh && ids.isEmpty() && f.isEmpty() && l.isEmpty() && g.isEmpty()) emptied = true
        main {
            notes = n; folders = f; labels = l; gone = g; unopened = false; unread = read.any { it.isFailure }; loaded = true
        }
    }

    /** Looks again and again, as Compose tells of changes only once the app has a page. */
    suspend fun awaitLoaded() { while (!loaded) delay(50) }

    /** Waits until all changes made so far are written. */
    suspend fun written() { write {}.await() }

    // ---- Notes ----

    fun note(id: String) = notes.find { it.id == id }

    /** Saves notes as they are now. With `touch` it counts as an edit of theirs. */
    fun save(changed: List<Note>, touch: Boolean = true) {
        if (changed.isEmpty()) return
        val time = now()
        val next = if (touch) changed.map { it.copy(updatedAt = time, deviceId = deviceId) } else changed
        val byId = next.associateBy { it.id }
        val known = notes.mapTo(HashSet()) { it.id }
        notes = notes.map { byId[it.id] ?: it } + next.filter { it.id !in known }
        gone = gone - byId.keys
        keep { for (note in next) { keepOld(note); records.put(listOf(note)) }; records.dropGone(byId.keys.toList()) }
    }
    fun save(note: Note, touch: Boolean = true) = save(listOf(note), touch)

    /** Saves a note that may be open, whose page then shows it anew. */
    fun rewrite(note: Note) { save(note); arrivals[note.id] = (arrivals[note.id] ?: 0) + 1 }

    /** Puts a note that came from OneDrive in place of the one here, whose text stays in its history. */
    fun take(note: Note) {
        val old = note(note.id)
        if (old != null && (old.title != note.title || old.body != note.body)) write { keepVersion(old) }
        save(note, touch = false)
        arrivals[note.id] = (arrivals[note.id] ?: 0) + 1
        val ids = note.attachments.map { it.id }
        if (old != null) deleteFiles(old.attachments.filter { it.id !in ids })
    }

    /** Deletes what has been in the trash for long. With an account `now` is OneDrive's time, as the phone's clock may be wrong. */
    fun emptyTrash(now: Instant) {
        val limit = now.minus(Duration.ofDays(TRASH_DAYS))
        deleteForever(notes.filter { it.trashed && it.trashedAt != null && runCatching { Instant.parse(it.trashedAt) }.getOrNull()?.isBefore(limit) == true })
    }

    fun deleteForever(list: List<Note>) {
        if (list.isEmpty()) return
        val ids = list.map { it.id }
        notes = notes.filter { it.id !in ids }
        gone = gone + ids
        // Copies of a note share its files.
        val used = notes.flatMapTo(HashSet()) { n -> n.attachments.map { it.id } }
        keep { records.deleteNotes(ids); records.deleteVersionsOf(ids); records.putGone(ids.map(::Gone)) }
        write { for (att in list.flatMap { it.attachments }) if (att.id !in used) fileOf(att).parentFile!!.deleteRecursively() }
    }

    /**
     * Notes are saved every moment while typing. Of those saves, keep the text as it was before a new round of edits, once every
     * ten minutes in a long one, and before a large part of the text disappears.
     */
    private val keptAt = HashMap<String, String>() // when, as `at` is when the text was written
    private fun keepOld(next: Note) {
        val old = runCatching { records.note(next.id) }.getOrNull() ?: return
        if (old.title == next.title && old.body == next.body) return
        val last = records.lastVersionAt(next.id)
        val removed = old.text.length - next.text.length
        fun minutes(from: String) = runCatching { Duration.between(Instant.parse(from), Instant.parse(next.updatedAt)).toMinutes() }.getOrDefault(Long.MAX_VALUE)
        if (last == null || minutes(old.updatedAt) >= 2 || minutes(keptAt[next.id] ?: last) >= 10 || (removed > 20 && removed > old.text.length * .3)) { keepVersion(old); keptAt[next.id] = next.updatedAt }
    }

    /** Puts a note's text in its history unless it is there already. Returns whether it was added. */
    fun keepVersion(note: Note): Boolean {
        if (note.title.isBlank() && note.text.isBlank()) return false
        if (records.hasVersion(note.id, note.title, note.body)) return false
        val all = records.versionIds(note.id)
        records.add(Version(noteId = note.id, at = note.updatedAt, title = note.title, body = note.body, text = note.text))
        records.deleteVersions(all.drop(MAX_VERSIONS - 1))
        return true
    }

    /** What was in the note before, newest first. */
    fun versions(id: String): Deferred<List<Version>> = write(report = false) { records.versions(id) }

    /** Puts the text of an earlier version in the note, with its pictures. The one it takes the place of is kept among the versions. */
    fun restore(version: Version) {
        val old = note(version.noteId) ?: return
        write { keepVersion(old) }
        save(old.copy(title = version.title, body = version.body, text = version.text, attachments = old.attachments + keptIn(version).filter { p -> old.attachments.none { it.id == p.id } }))
        arrivals[old.id] = (arrivals[old.id] ?: 0) + 1
    }

    // ---- Folders and labels ----

    fun save(folder: Folder) = saveFolders(listOf(folder))
    fun saveFolders(changed: List<Folder>) {
        // A page that was open for long may not have heard of a lock that came meanwhile.
        val next = changed.map { f -> folders.find { it.id == f.id }.let { if (it == null) f else f.withLockOf(it) }.copy(updatedAt = now()) }
        val ids = next.map { it.id }
        folders = folders.filter { it.id !in ids } + next
        gone = gone - ids.toSet()
        keep { records.putFolders(next); records.dropGone(ids) }
    }

    /** Locks a folder or takes its lock off, on all devices. The folder is not said to be edited, or its old name would win over a new one from elsewhere. */
    fun lock(id: String, on: Boolean) {
        val next = folders.find { it.id == id }?.lock(on) ?: return
        folders = folders.map { if (it.id == id) next else it }
        keep { records.putFolders(listOf(next)) }
    }

    /** The lists as they are after syncing. */
    fun replaceFolders(list: List<Folder>) {
        val away = folders.map { it.id } - list.map { it.id }.toSet()
        folders = list
        keep { away.forEach(records::deleteFolder); records.putFolders(list) }
    }
    fun replaceLabels(list: List<Label>) {
        val away = labels.map { it.id } - list.map { it.id }.toSet()
        labels = list
        keep { away.forEach(records::deleteLabel); records.putLabels(list) }
    }

    /** What is in the folder moves up one level, and from the top to the inbox. */
    fun delete(folder: Folder) {
        val up = folder.parentId?.takeIf { id -> folders.any { it.id == id } }
        val inside = folders.filter { it.parentId == folder.id }.map { it.copy(parentId = up) }
        folders = folders.filter { it.id != folder.id }
        gone = gone + folder.id
        keep { records.deleteFolder(folder.id); records.putGone(listOf(Gone(folder.id))) }
        saveFolders(inside)
        save(notes.filter { it.folderId == folder.id }.map { it.copy(folderId = up) }, touch = false)
    }

    /** Moves the folder with all that is in it, to the top without a parent. It comes after those arranged by hand there. */
    fun move(folder: Folder, parentId: String?) = save(folder.copy(parentId = parentId, order = null))

    /** Puts the folders under one parent in this order. */
    fun arrange(order: List<Folder>) = saveFolders(order.mapIndexed { i, f -> f.copy(order = i) }.filter { f -> order.first { it.id == f.id }.order != f.order })

    fun save(label: Label) {
        val next = label.copy(updatedAt = now())
        labels = labels.filter { it.id != label.id } + next
        gone = gone - label.id
        keep { records.putLabels(listOf(next)); records.dropGone(listOf(label.id)) }
    }

    fun delete(label: Label) {
        labels = labels.filter { it.id != label.id }
        gone = gone + label.id
        keep { records.deleteLabel(label.id); records.putGone(listOf(Gone(label.id))) }
        save(notes.filter { label.id in it.labels }.map { it.copy(labels = it.labels - label.id) }, touch = false)
    }

    // ---- Attachments ----

    fun fileOf(att: Attachment) = File(folder, "files/${safeName(att.id)}/${safeName(att.name)}")
    /** A small copy of a picture whose file was removed from the phone. Both it and the note of the removal lie beside where the file was. */
    private fun smallOf(att: Attachment) = File(fileOf(att).parentFile!!, ".small")
    private fun freedMark(att: Attachment) = File(fileOf(att).parentFile!!, ".freed")

    /** What there is here to show of a picture. */
    fun shownFile(att: Attachment) = fileOf(att).let { file -> if (file.exists()) file else smallOf(att).takeIf { it.exists() } ?: file }

    /** Whether the file was removed to make room, so that it comes back only when it is wanted. */
    fun isFreed(att: Attachment) = freedMark(att).exists()

    /** Removes the file from the phone. `shrink` makes the small copy of a picture. The caller has made sure that OneDrive has it. Not for the main thread. */
    fun free(att: Attachment, shrink: (from: File, to: File) -> Unit) {
        if (att.isPicture) runCatching { shrink(fileOf(att), smallOf(att)) }
        check(freedMark(att).createNewFile() || freedMark(att).exists())
        fileOf(att).delete()
    }

    /** The file is here again. */
    fun brought(att: Attachment) { freedMark(att).delete(); smallOf(att).delete() }

    /** The day a file was last opened decides when a large one may go. */
    fun used(att: Attachment) { fileOf(att).setLastModified(System.currentTimeMillis()) }

    private fun safeName(name: String) = name.replace(Regex("""[\\/:*?"<>|%#\u0000-\u001f]"""), "_").trimStart('.').takeLast(80).let { if (File.separatorChar == '\\') onWindows(it) else it }.ifEmpty { "file" }

    /** Copies a file into the app. Not for the main thread. */
    fun add(name: String, mime: String, from: InputStream): Attachment {
        val att = Attachment(buildJsonObject {
            put("id", newKey()); put("name", name)
            put("type", if (mime.startsWith("image/")) "image" else if (mime.startsWith("video/")) "video" else "file")
            put("mime", mime); put("size", 0); put("driveItemId", ""); put("uploaded", false); put("hasThumb", false)
        })
        val to = fileOf(att)
        copy(from, to)
        return Attachment(JsonObject(att.json + ("size" to JsonPrimitive(to.length()))))
    }

    /** Moves a file the app made itself to where the attachments are. */
    fun adopt(file: File, name: String, mime: String, more: Map<String, JsonElement> = emptyMap()): Attachment {
        val att = Attachment(buildJsonObject {
            put("id", newKey()); put("name", name); put("type", "file"); put("mime", mime); put("size", file.length())
            put("driveItemId", ""); put("uploaded", false); put("hasThumb", false)
            more.forEach { (k, v) -> put(k, v) }
        })
        val to = fileOf(att)
        to.parentFile!!.mkdirs()
        check(file.renameTo(to)) { "$name was not saved" }
        return att
    }

    // A picture that was taken out of a note stays here while an earlier version shows it, with what is known of it beside it.
    private fun aboutKept(id: String) = File(folder, "files/${safeName(id)}/.about")
    private fun shownBefore(id: String) = records.inVersions("data-attachment=\"$id\"")

    /** Before a picture is taken out of an open note, whose versions can be looked at while it is still open. */
    fun remember(att: Attachment) { if (att.isPicture) write { if (fileOf(att).exists()) aboutKept(att.id).writeText(att.json.toString()) } }

    /** The pictures of an earlier version that are only kept for it. */
    fun keptIn(version: Version): List<Attachment> = Regex("data-attachment=\"([^\"]+)\"").findAll(version.body).map { it.groupValues[1] }.distinct().mapNotNull { id ->
        runCatching { Attachment(Json.parseToJsonElement(aboutKept(id).readText()).jsonObject) }.getOrNull()?.placed(null)?.takeIf { fileOf(it).exists() }
    }.toList()

    /** Deletes the kept pictures whose versions are gone. Only when the app starts, as an open note may still bring one back. */
    private fun dropKept(notes: List<Note>) {
        val used = notes.flatMapTo(HashSet()) { n -> n.attachments.map { it.id } }
        for (dir in File(folder, "files").listFiles().orEmpty()) {
            val about = File(dir, ".about").takeIf { it.exists() } ?: continue
            val id = runCatching { Attachment(Json.parseToJsonElement(about.readText()).jsonObject).id }.getOrNull()
            if (id != null && id in used) about.delete() else if (id == null || !shownBefore(id)) dir.deleteRecursively()
        }
    }

    /** Removes files that were taken out of a note, except those another note has too and pictures of earlier versions. */
    fun deleteFiles(list: List<Attachment>) {
        val used = notes.flatMapTo(HashSet()) { n -> n.attachments.map { it.id } }
        val gone = list.filter { it.id !in used }
        if (gone.isNotEmpty()) write {
            for (att in gone) if (att.isPicture && fileOf(att).exists() && shownBefore(att.id)) aboutKept(att.id).writeText(att.json.toString()) else fileOf(att).parentFile!!.deleteRecursively()
        }
    }

    fun copy(from: InputStream, to: File) {
        to.parentFile!!.mkdirs()
        val part = File(to.path + ".part")
        part.outputStream().use { from.copyTo(it) }
        check(part.renameTo(to)) { "${to.name} was not saved" }
    }

    /** Shows what a backup brought. */
    fun reload() {
        val (n, f, l) = Triple(records.noteIds().mapNotNull { records.note(it) }, records.folders(), records.labels())
        val back = (n.map { it.id } + f.map { it.id } + l.map { it.id }).toSet()
        records.dropGone(back.toList())
        main { notes = n; folders = f; labels = l; gone = gone - back }
    }
}
