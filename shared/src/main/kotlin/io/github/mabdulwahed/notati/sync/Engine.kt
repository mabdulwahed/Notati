package io.github.mabdulwahed.notati.sync

import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.logging.Level
import java.util.logging.Logger

private val log = Logger.getLogger("Engine")

/**
 * Brings the phone, or the computer, and the app's folder in OneDrive to the same state:
 * notes/<id>.json, folders.json, labels.json and attachments/<note id>/<name>.
 *
 * What changed here is found by comparing with what was last sent, so nothing has to be marked while notes are written. Notes are
 * compared and replaced on the main thread, where they are edited, and only the network and the marks are waited for elsewhere.
 */
class Engine(private val store: Store, private val database: MarksShelf, private val drive: Drive, private val beforeChange: (String) -> Unit = {}, private val shrink: (from: File, to: File) -> Unit = { _, _ -> }, private val conflictName: (String) -> String) {
    private val marks get() = database.marks()
    private suspend fun <T> io(work: () -> T): T = withContext(Dispatchers.IO) { work() }

    /** `waiting` files are left for Wi-Fi. `again` asks for another round, as something changed on both sides meanwhile. `broken` are the names of notes there that can't be read, `refused` those of files that OneDrive does not take. */
    class Result(val waiting: Int, val again: Boolean, val broken: List<String> = emptyList(), val refused: List<String> = emptyList())

    private val hashes = HashMap<String, Pair<Note, String>>()
    private suspend fun hashAll(notes: List<Note>): Map<String, String> {
        val old = HashMap(hashes)
        val new = withContext(Dispatchers.Default) { notes.associate { n -> n.id to (old[n.id]?.takeIf { it.first === n } ?: (n to hashOf(n))) } }
        hashes.clear(); hashes.putAll(new)
        return new.mapValues { it.value.second }
    }

    private fun worthSending(note: Note, mark: NoteMark?) = mark != null || !(note.isEmpty || note.isUntouchedSample)

    suspend fun hasNews(): Boolean {
        val known = io { marks.notes() }.associateBy { it.id }
        val now = hashAll(store.notes)
        if (known.keys.any { it !in now } || store.notes.any { worthSending(it, known[it.id]) && known[it.id]?.hash != now[it.id] }) return true
        return listOf(Folders(), Labels()).any { val (hash, sent) = it.hash() to io { marks.meta("${it.name}.hash") }; hash != sent && !(sent == null && it.list().isEmpty()) }
    }

    /** `largeToo` is asked again while large files are sent, as Wi-Fi can go meanwhile. */
    suspend fun run(largeToo: () -> Boolean, onProgress: (String?) -> Unit = {}): Result {
        var again = false
        // What is known of OneDrive must not be trusted more than what is on the phone.
        if (store.emptied) { io { database.forget() }; store.emptied = false }
        store.secure()
        val told = store.gone
        // Notes that are missing here though nobody deleted them come back from there.
        val missing = io { marks.notes() }.filter { store.note(it.id) == null && it.id !in store.gone }
        if (missing.isNotEmpty()) io { marks.dropMeta("link"); missing.forEach { marks.dropNote(it.id) } }

        // 1. What is new there
        val link = io { marks.meta("link") }
        var whole = link == null
        val (items, next) = io {
            try { drive.changes(link) } catch (e: DriveError) {
                // The link is too old, or the folder was deleted and made anew.
                if (link == null || (e.status != 404 && e.status != 410 && e.status != 400)) throw e
                whole = true
                drive.changes(null)
            }
        }
        val listed = items.filter { !it.deleted }.mapTo(HashSet()) { it.id }
        val gone = items.filter { it.deleted }.mapTo(HashSet()) { it.id }
        for (mark in io { marks.notes() }) if (mark.itemId in gone || (whole && mark.itemId !in listed)) lost(mark)
        val broken = brokenBefore().apply { keys -= items.map { it.id }.toSet(); if (whole) keys.retainAll(listed) }
        val before = io { marks.notes() }.associateBy { it.id }
        val new = items.mapNotNull { item ->
            val id = NOTE.matchEntire(item.name)?.groupValues?.get(1)?.takeIf { item.isFile && !item.deleted } ?: return@mapNotNull null
            val mark = before[id]
            if (mark?.eTag == item.eTag) null else id to item // else sent from here
        }
        // Read a few at a time, as each waits for its answer, and a new phone reads them all.
        for (some in new.chunked(AT_ONCE)) for ((id, item, there) in coroutineScope { some.map { (id, item) -> async { Triple(id, item, read(item)) } }.awaitAll() }) {
            val note = there.getOrElse {
                // One that is here as well is sent again in its place. Any other is left as it is.
                if (store.note(id) != null) io { marks.put(NoteMark(id, item.id, item.eTag, "")) } else { broken[item.id] = item.name; io { marks.dropNote(id) } }
                null
            }
            if (note?.id != id) continue
            val mark = io { marks.note(id) }
            if (mark != null && store.note(id) == null) deletedHere(mark, item, note) else take(item, note)
        }
        io { marks.put(Meta("broken", JsonObject(broken.mapValues { JsonPrimitive(it.value) }).toString())) }
        // After the notes, as most of these files went because their note let go of them.
        for (mark in io { marks.files() }) if (mark.itemId in gone || (whole && mark.itemId !in listed)) lost(mark)

        // 2. Folders and labels are lists that are merged
        for (list in listOf(Folders(), Labels())) list.sync(whole || gone.isNotEmpty() || items.any { it.name == list.name + ".json" })

        // 3. What was deleted here. OneDrive keeps it in its recycle bin for a while.
        var sure = broken.isEmpty() // the files of a note that can't be read look as if no note had them
        for (mark in io { marks.notes() }) if (store.note(mark.id) == null && mark.id in store.gone) {
            try { io { drive.remove(mark.itemId, mark.eTag); marks.dropNote(mark.id) }; deleted += mark.id } catch (e: DriveError) {
                if (e.status != 412) throw e
                // Changed there since step 1
                again = true; sure = false
                try {
                    val there = io { drive.readAt("notes/${mark.id}.json") }
                    if (there == null) io { marks.dropNote(mark.id) } else deletedHere(mark, there.first, noteOf(there.second))
                } catch (e: Unreadable) { log.log(Level.WARNING, "left as it is", e); io { marks.dropNote(mark.id) } }
            }
        }
        if (sure) for (mark in io { marks.files() }) if (store.notes.none { n -> n.attachments.any { it.id == mark.id } }) io { drive.remove(mark.itemId); marks.dropFile(mark.id) }
        removeEmptyFolders()

        // 4. Files before the notes that name them, but no note waits for a large one
        sendFiles(large = false, { true }, onProgress)

        // 5. Notes that were changed here
        if (sendNotes()) again = true
        io { marks.put(Meta("link", next)) }
        store.forgetGone(told - io { marks.notes() }.map { it.id }.toSet())

        // 6. The large files, and the notes that now know where those are
        if (largeToo() && sendFiles(large = true, largeToo, onProgress) && sendNotes()) again = true

        val large = largeToo()
        fetchMissing(large)
        drive.time?.let(store::emptyTrash)
        val files = store.notes.flatMap { it.attachments }.distinctBy { it.id }
        val sent = io { marks.files() }.mapTo(HashSet()) { it.id }
        val waiting = if (large) 0 else io { files.count { it.isLarge && it.id !in sent && store.fileOf(it).exists() } }
        return Result(waiting, again, broken.values.toList(), files.filter { it.id in refused && it.id !in sent }.map { it.name })
    }

    /** Returns whether one had changed there meanwhile. */
    private suspend fun sendNotes(): Boolean {
        var again = false
        val notes = store.notes
        store.secure()
        val now = hashAll(notes)
        val known = io { marks.notes() }.associateBy { it.id }
        // Those that were sent before there were bases, and those of notes that are gone
        val bases = io { marks.bases() }.toSet()
        val without = notes.filter { "base.${it.id}" !in bases && known[it.id]?.hash == now[it.id] }
        val old = bases.filter { it.removePrefix("base.") !in known }
        if (without.isNotEmpty() || old.isNotEmpty()) io { marks.putAll(without.map { Meta("base.${it.id}", baseOf(it).toString()) }); old.forEach(marks::dropMeta) }
        for (note in notes) {
            val mark = known[note.id]
            if (now[note.id] == mark?.hash || !worthSending(note, mark)) continue
            val path = "notes/${note.id}.json"
            try {
                // Kept before it goes, as the answer can be lost after OneDrive has the note.
                val item = io { marks.put(Meta("sending.${note.id}", now.getValue(note.id))); drive.write(path, note.toJson(), mark?.eTag) }
                io { marks.put(NoteMark(note.id, item.id, item.eTag, now.getValue(note.id))); marks.put(Meta("base.${note.id}", baseOf(note).toString())); marks.dropMeta("sending.${note.id}") }
            } catch (e: DriveError) {
                if (e.status != 412 && e.status != 404) throw e
                // Changed or deleted there since step 1
                again = true
                try {
                    val there = io { drive.readAt(path) }
                    if (there == null) io { marks.dropNote(note.id) } else take(there.first, noteOf(there.second))
                } catch (e: Unreadable) { log.log(Level.WARNING, "left for the next round", e) }
            }
        }
        return again
    }

    /** The notes there that could not be read when they last changed, by the ids of their files. */
    private suspend fun brokenBefore(): MutableMap<String, String> = io { marks.meta("broken") }?.let { jsonOf(it) }.orEmpty().mapValuesTo(HashMap()) { it.value.jsonPrimitive.content }

    /** A failure is that the file is no note. It is null if it is gone. */
    private suspend fun read(item: Item): kotlin.Result<Note?> = io {
        try { kotlin.Result.success(noteOf(drive.read(item.id))) } catch (e: DriveError) { if (e.status == 404) kotlin.Result.success(null) else throw e } catch (e: Unreadable) { log.log(Level.WARNING, "not a note: ${item.name}", e); kotlin.Result.failure(e) }
    }

    /**
     * Deleted there. It goes here too if it was in the trash. One that was not is sent again: that happens when the whole folder is
     * deleted in OneDrive, which must not empty the phone.
     */
    private suspend fun lost(mark: NoteMark) {
        beforeChange(mark.id)
        val note = store.note(mark.id)
        if (note != null && note.trashed && hashOf(note) == mark.hash) { store.deleteForever(listOf(note)); deleted += note.id }
        io { marks.dropNote(mark.id) }
    }

    /** Notes that are gone for good, whose folders of files are not needed any more. */
    private val deleted = HashSet<String>()

    /**
     * Each note's files are in a folder of their own, which is left empty when they go. The folder of a deleted note goes at once.
     * Any other empty one waits a day, as another phone makes a folder before a long upload into it is done.
     */
    private suspend fun removeEmptyFolders() {
        val now = Instant.now()
        val last = io { marks.meta("swept") }?.let { runCatching { Instant.parse(it) }.getOrNull() }
        if (deleted.isEmpty() && last != null && last.isAfter(now.minus(DAY))) return
        val gone = deleted.toSet()
        io {
            for (folder in drive.emptyFolders("attachments")) if (folder.name in gone || folder.changed.isBefore(now.minus(DAY))) drive.remove(folder.id)
            marks.put(Meta("swept", now.toString()))
        }
        deleted -= gone
    }

    private suspend fun lost(mark: FileMark) {
        val with = store.notes.filter { n -> n.attachments.any { it.id == mark.id && it.uploaded } }
        store.save(with.map { n -> n.copy(attachments = n.attachments.map { if (it.id == mark.id) it.placed(null) else it }) }, touch = false)
        io { marks.dropFile(mark.id) }
    }

    /** A note that was deleted here for good and has changed there. It goes there too, unless it was brought back or written in since. */
    private suspend fun deletedHere(mark: NoteMark, item: Item, there: Note) {
        if (there.trashed || hashOf(there) == mark.hash) return io { marks.put(mark.copy(itemId = item.id, eTag = item.eTag)) }
        io { marks.dropNote(mark.id) }
        take(item, there)
    }

    /** Puts a note from OneDrive in the place of the one here, or beside it if both were changed. */
    private suspend fun take(item: Item, there: Note) {
        beforeChange(there.id)
        val (mark, sending, base) = io { Triple(marks.note(there.id), marks.meta("sending.${there.id}"), marks.meta("base.${there.id}")?.let(::jsonOf)) }
        // From here to the marks nothing is waited for, so no edit comes in between.
        val here = store.note(there.id)
        if (here == null && mark != null) return // deleted here meanwhile
        val hash = hashOf(there)
        val hereHash = here?.let(::hashOf)
        // Sent from here, though its answer never came. What was written or deleted here since is newer, and goes there next.
        val own = hash == sending && (here != null || there.id in store.gone)
        if (hereHash != hash && !own) {
            if (here == null || mark?.hash == hereHash || mark == null && here.isUntouchedSample) store.take(there)
            else {
                val order = compareValues(timeOf(there), timeOf(here))
                val merged = if (mark == null || base == null) null else if (order >= 0) merge(base, there, here) else merge(base, here, there)
                val sameText = there.title == here.title && there.body == here.body && there.attachments.map { it.id } == here.attachments.map { it.id }
                if (merged != null) { if (merged != here) store.take(merged) }
                else if (order > 0) { if (!sameText) store.save(copyOf(here), touch = false); store.take(there) }
                else if (order < 0 && !sameText) store.save(copyOf(there), touch = false)
            }
        }
        store.secure() // a mark says that the note is here
        io {
            marks.put(NoteMark(there.id, item.id, item.eTag, hash)); marks.put(Meta("base.${there.id}", baseOf(there).toString()))
            marks.put(there.attachments.mapNotNull { a -> a.driveItemId?.let { FileMark(a.id, it) } })
        }
    }

    /** What a note was when both sides were last the same: its fields, and only a hash of what is written in it. */
    private fun baseOf(note: Note) = JsonObject(note.toJson() - WORDS + ("words" to JsonPrimitive(hashOf(note.title + "\u0000" + note.body + "\u0000" + note.attachments.joinToString(" ") { it.id }))))

    /**
     * Two edits of one note put together, each field from where it was changed, and from the newer one if it was on both sides.
     * Null if both wrote in it, or if only one threw it away.
     */
    private fun merge(base: JsonObject, newer: Note, older: Note): Note? {
        val (n, o) = baseOf(newer) to baseOf(older)
        if (newer.trashed != older.trashed || (n["words"] != base["words"] && o["words"] != base["words"] && n["words"] != o["words"])) return null
        val words = if (n["words"] == base["words"]) older else newer
        val fields = (n.keys + o.keys - "words").mapNotNull { key -> (if (n[key] == base[key]) o[key] else n[key])?.let { key to it } }.toMap()
        fun labels(json: JsonObject) = (json["labels"] as? JsonArray).orEmpty()
        val labels = (labels(n) + labels(o)).distinct().filter { it !in labels(base) || (it in labels(n) && it in labels(o)) }
        return Note.of(JsonObject(words.toJson().filterKeys { it in WORDS } + fields + ("labels" to JsonArray(labels)))).copy(updatedAt = newer.updatedAt, deviceId = newer.deviceId)
    }
    private fun copyOf(note: Note) = note.copy(id = newKey(), title = conflictName(note.title))

    /** What OneDrive refused, and when. Each is tried again after an hour, as sending it over and over would cost data. */
    private val refused = HashMap<String, Long>()

    private class NotNow : IOException("large files wait")

    /** Sends the files that are not there, either the large ones or the others. Returns whether there were any. */
    private suspend fun sendFiles(large: Boolean, allowed: () -> Boolean, onProgress: (String?) -> Unit): Boolean {
        val context = currentCoroutineContext()
        var sent = false
        val there = io { marks.files() }.associateTo(HashMap()) { it.id to it.itemId }
        all@ for (note in store.notes) for (att in note.attachments) {
            if (att.isLarge != large) continue
            // The marks are trusted, not the note: one from a backup says it was sent, but perhaps to a folder that is gone.
            var itemId = there[att.id] // two notes can have the same file
            if (itemId != null && att.uploaded && att.driveItemId == itemId) continue
            if (itemId == null) {
                val file = store.fileOf(att)
                if (!io { file.exists() } || refused[att.id].let { it != null && System.currentTimeMillis() - it < HOUR }) continue
                if (!allowed()) break@all
                onProgress(att.name)
                val key = "upload.${att.id}"
                val session = object : Drive.Session {
                    override var url: String?
                        get() = marks.meta(key)
                        set(to) { if (to == null) marks.dropMeta(key) else marks.put(Meta(key, to)) }
                }
                try {
                    itemId = io { drive.upload("attachments/${note.id}/${pathName(note, att)}", file, att.mime, session) {
                        // Before each piece. What was sent stays there, and the rest follows another time.
                        context.ensureActive()
                        if (!allowed()) throw NotNow()
                        onProgress("${att.name} ${(it * 100).toInt()}%")
                    } }.id
                } catch (e: NotNow) { break@all } catch (e: DriveError) {
                    // One file that OneDrive does not take must not hold back the notes and the other files.
                    if (e.status !in ONLY_THIS) throw e
                    log.warning("refused: ${e.message}")
                    refused[att.id] = System.currentTimeMillis()
                    io { session.url = null }
                    continue
                }
                refused -= att.id
                there[att.id] = itemId
                io { marks.put(listOf(FileMark(att.id, itemId))) }
            }
            sent = true
            // The note may have changed while its file was on its way.
            store.note(note.id)?.takeIf { n -> n.attachments.any { it.id == att.id } }?.let { n ->
                store.save(n.copy(attachments = n.attachments.map { if (it.id == att.id) it.placed(itemId) else it }), touch = false)
            }
        }
        onProgress(null)
        return sent
    }

    /** Two files of one name in a note become "a.jpg" and "a (2).jpg". */
    private fun pathName(note: Note, att: Attachment): String {
        val n = note.attachments.filter { it.name == att.name }.indexOfFirst { it.id == att.id } + 1
        val name = if (n < 2) att.name else "${att.name.substringBeforeLast('.')} ($n)" + att.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val allowed = name.replace(Regex("""["*:<>?/\\|]"""), "_").replace("_vti_", "_vti-").trimEnd('.', ' ').trimStart().ifEmpty { "file" }
        return if (NOT_ALLOWED.matches(allowed)) "_$allowed" else allowed
    }

    private val notThere = HashSet<String>()

    /** Files other phones added, or those of before this app was installed. Large ones are read when they are opened. */
    private suspend fun fetchMissing(largeToo: Boolean) {
        val wanted = store.notes.filter { !it.trashed }.flatMap { it.attachments }.distinctBy { it.id }.filter { att -> att.driveItemId != null && !att.isLarge && (largeToo || att.isPicture) && att.driveItemId !in notThere }
        val missing = io { wanted.filter { !store.fileOf(it).exists() && !store.isFreed(it) } }
        for (some in missing.chunked(AT_ONCE)) coroutineScope {
            for (att in some) launch { try { fetch(att) } catch (e: DriveError) { if (e.wait > 0) throw e; if (e.status == 404) notThere += att.driveItemId!!; log.log(Level.WARNING, "not fetched", e) } }
        }
    }

    /** The files that are on their way here. */
    private val coming = HashMap<String, CompletableDeferred<Unit>>()

    /** Brings a file. Whoever wants one that is on its way waits for that. For the main thread. */
    suspend fun fetch(att: Attachment) {
        val id = att.driveItemId ?: throw IOException("not in OneDrive")
        coming[att.id]?.let { return it.await() }
        val done = CompletableDeferred<Unit>()
        coming[att.id] = done
        try {
            io { if (!store.fileOf(att).exists()) drive.download(id, store.fileOf(att)); store.brought(att) }
            store.fetched++
            done.complete(Unit)
        } catch (e: Exception) {
            // That one was given up says nothing about those who wait.
            done.completeExceptionally(if (e is CancellationException) IOException("stopped") else e)
            throw e
        } finally { coming -= att.id }
    }

    /** What could be removed from the phone, as OneDrive should have it. Not for the main thread. */
    fun removable(notes: List<Note>) = notes.flatMap { it.attachments }.distinctBy { it.id }.filter { it.uploaded && it.driveItemId != null && store.fileOf(it).exists() }

    /** Removes files over `limit` bytes that nobody opened since `before`. */
    suspend fun freeOld(limit: Long, before: Long): Long {
        val notes = store.notes
        return free(io { removable(notes).filter { store.fileOf(it).run { length() > limit && lastModified() < before } } })
    }

    /** Removes files from the phone, each after OneDrive has said that it has all of it. Returns how many bytes that made free. */
    suspend fun free(files: List<Attachment>): Long {
        var bytes = 0L
        for (att in files) bytes += io {
            val file = store.fileOf(att)
            val size = file.length()
            if (size == 0L || drive.sizeOf(att.driveItemId!!) != size) 0 else { store.free(att, shrink); size }
        }
        return bytes
    }

    /** How many files are only in OneDrive. Another account can't bring them. */
    suspend fun away() = store.notes.flatMap { it.attachments }.distinctBy { it.id }.let { all -> io { all.count { it.driveItemId != null && !store.fileOf(it).exists() } } }

    /** For another account: everything here is sent to it, as if it had never been sent. */
    suspend fun forget() {
        val with = store.notes.filter { n -> n.attachments.any { it.uploaded && store.fileOf(it).exists() } }
        store.save(with.map { n -> n.copy(attachments = n.attachments.map { if (it.uploaded && store.fileOf(it).exists()) it.placed(null) else it }) }, touch = false)
        io { database.forget() }
    }

    private fun noteOf(json: JsonObject) = try { Note.of(json) } catch (e: IllegalArgumentException) { throw Unreadable(e) } catch (e: NoSuchElementException) { throw Unreadable(e) }
    private fun timeOf(note: Note) = runCatching { Instant.parse(note.updatedAt) }.getOrDefault(Instant.EPOCH)

    // ---- Folders and labels ----

    /** An entry of a list. The one that was edited last wins, and what was deleted is remembered so that it does not come back. */
    private class Entry(val id: String, val at: String, val json: JsonObject)

    private abstract inner class Shared(val name: String) {
        abstract fun list(): List<Entry>
        abstract fun replace(with: List<JsonObject>)
        /** The one that wins, with what must not be lost of the other. */
        open fun join(winner: JsonObject, other: JsonObject) = winner
        fun hash() = hashOf(JsonArray(list().sortedBy { it.id }.map { it.json }).toString())

        private fun deletedOf(json: JsonObject?) = (json?.get("deleted") as? JsonObject).orEmpty().mapNotNull { (id, at) -> (at as? JsonPrimitive)?.contentOrNull?.let { id to it } }.toMap()
        private fun entriesOf(json: JsonObject?) = (json?.get("items") as? JsonArray).orEmpty().map { it.jsonObject }.mapNotNull { j -> j.string("id")?.let { Entry(it, j.string("updatedAt").orEmpty(), j) } }

        /** Adds what was deleted from the list since it was last the same on both sides. */
        private fun deletions(base: Set<String>, deleted: Map<String, String>, at: String): Map<String, String> {
            val ids = list().mapTo(HashSet()) { it.id }
            return deleted + (base - ids).filter { it in store.gone && it !in deleted }.associateWith { at }
        }

        private fun merge(a: List<Entry>, b: List<Entry>, deleted: Map<String, String>): List<Entry> {
            val all = LinkedHashMap<String, Entry>()
            for (e in b + a) {
                val old = all[e.id]
                all[e.id] = if (old == null) e else { val (won, lost) = if (e.at > old.at) e to old else old to e; Entry(won.id, won.at, join(won.json, lost.json)) }
            }
            return all.values.filter { e -> deleted[e.id]?.let { it < e.at } ?: true }.sortedBy { it.id }
        }

        suspend fun sync(changedThere: Boolean) {
            val sent = io { marks.meta("$name.hash") }
            if (!changedThere && sent == hash()) return
            val base = io { marks.meta("$name.base") }?.split(' ')?.filterTo(HashSet()) { it.isNotEmpty() }.orEmpty()
            val before = io { marks.meta("$name.deleted") }?.let { deletedOf(buildJsonObject { put("deleted", Json.parseToJsonElement(it)) }) }.orEmpty()
            // One that can't be read is written anew from what is here, and kept beside it.
            val there = io { try { drive.readAt("$name.json") } catch (e: Unreadable) { log.log(Level.WARNING, name, e); drive.duplicate("$name.json", "$name-${now().take(19).replace(':', '-')}.json"); null } }
            val now = now()
            val theirs = deletedOf(there?.second)
            fun joined(a: Map<String, String>, b: Map<String, String>) = (a.keys + b.keys).associateWith { maxOf(a[it].orEmpty(), b[it].orEmpty()) }
            // What is here is taken after the wait, and nothing is waited for until it is replaced.
            val deleted = joined(deletions(base, before, now), theirs)
            val merged = merge(list(), entriesOf(there?.second), deleted)
            if (merged.map { it.json }.toSet() != list().map { it.json }.toSet()) replace(merged.map { it.json })
            val hash = hash()
            val out = buildJsonObject {
                put("items", JsonArray(merged.map { it.json }))
                putJsonObject("deleted") { deleted.toSortedMap().forEach { (id, at) -> put(id, at) } }
                put("updatedAt", now)
            }
            val same = there != null && there.second["deleted"] == out["deleted"] && there.second["items"] == out["items"]
            if (!same && !(there == null && merged.isEmpty() && deleted.isEmpty())) io { drive.write("$name.json", out, there?.first?.eTag) }
            store.secure()
            io {
                marks.put(Meta("$name.base", merged.joinToString(" ") { it.id })); marks.put(Meta("$name.deleted", out.getValue("deleted").toString())); marks.put(Meta("$name.hash", hash))
            }
        }
    }
    private inner class Folders : Shared("folders") {
        override fun list() = store.folders.map { Entry(it.id, it.updatedAt, it.toJson()) }
        override fun replace(with: List<JsonObject>) = store.replaceFolders(with.map(Folder::of))
        override fun join(winner: JsonObject, other: JsonObject) = withLock(winner, other)
    }
    private inner class Labels : Shared("labels") {
        override fun list() = store.labels.map { Entry(it.id, it.updatedAt, it.toJson()) }
        override fun replace(with: List<JsonObject>) = store.replaceLabels(with.map(Label::of))
    }

    private companion object {
        const val AT_ONCE = 6
        /** What is written in a note, and what every edit changes. */
        val WORDS = setOf("id", "title", "body", "text", "attachments", "createdAt", "updatedAt", "deviceId")
        const val HOUR = 60 * 60 * 1000L
        /** Answers that are about one file: its name, its size, or no room for it. */
        val ONLY_THIS = setOf(400, 403, 409, 413, 415, 507)
        /** Names that OneDrive does not take. */
        val NOT_ALLOWED = Regex("""(CON|PRN|AUX|NUL|COM\d|LPT\d)(\..*)?|\.lock|desktop\.ini|~\$.*""", RegexOption.IGNORE_CASE)
        val DAY: Duration = Duration.ofDays(1)
        val NOTE = Regex("([0-9a-fA-F-]{36})\\.json")
        fun hashOf(note: Note) = hashOf(note.toJson().toString())
        fun hashOf(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
