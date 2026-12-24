package io.github.mabdulwahed.notati.data

import kotlinx.serialization.json.*
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// A backup is one ZIP file, the same as the web version's: notati.json with every note, folder and label, and
// files/<attachment id>/<name> with the attachments.
private const val DATA = "notati.json"
private const val FORMAT = 1
private fun pathOf(att: Attachment) = "files/${att.id}/" + att.name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_")

class NotABackup : Exception()

/** `missing` counts attachments whose file was nowhere to be found. */
data class Restored(val added: Int, val inHistory: Int, val same: Int, val missing: Int)

/** Not for the main thread. Returns how many attachments had no file here. */
fun Store.saveBackup(to: OutputStream, notes: List<Note>, folders: List<Folder>, labels: List<Label>): Int = ZipOutputStream(to.buffered()).use { zip ->
    val data = buildJsonObject {
        put("app", "notati"); put("format", FORMAT); put("createdAt", now())
        putJsonArray("notes") { notes.forEach { add(it.toJson()) } }
        putJsonArray("folders") { folders.forEach { add(it.toJson()) } }
        putJsonArray("labels") { labels.forEach { add(it.toJson()) } }
    }
    zip.putNextEntry(ZipEntry(DATA)); zip.write(data.toString().toByteArray()); zip.closeEntry()
    var missing = 0
    for (att in notes.flatMap { it.attachments }.distinctBy { it.id }) {
        val file = fileOf(att)
        if (!file.exists()) { missing++; continue }
        zip.putNextEntry(ZipEntry(pathOf(att))); file.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
    }
    missing
}

/**
 * Brings back what is missing and never replaces a note that is already here: where its text differs, the text from the backup goes
 * into that note's history.
 */
fun Store.restoreBackup(file: File) = write(report = false) {
    try {
        ZipFile(file).use { zip ->
            val data: JsonObject
            val notes: List<Note>
            val folders: List<Folder>
            val labels: List<Label>
            try {
                val entry = zip.getEntry(DATA) ?: throw NotABackup()
                data = Json.parseToJsonElement(zip.getInputStream(entry).reader().readText()).jsonObject
                if (data["app"]?.jsonPrimitive?.content != "notati" || data.getValue("format").jsonPrimitive.int > FORMAT) throw NotABackup()
                notes = data.getValue("notes").jsonArray.map { Note.of(it.jsonObject) }
                folders = (data["folders"] as? JsonArray).orEmpty().map { Folder.of(it.jsonObject) }
                labels = (data["labels"] as? JsonArray).orEmpty().map { Label.of(it.jsonObject) }
            } catch (e: IllegalArgumentException) { throw NotABackup() } catch (e: NoSuchElementException) { throw NotABackup() }

            val hereFolders = records.folders().map { it.id }
            records.putFolders(folders.filter { it.id !in hereFolders }.map { it.copy(updatedAt = now()) })
            val hereLabels = records.labels().map { it.id }
            records.putLabels(labels.filter { it.id !in hereLabels }.map { it.copy(updatedAt = now()) })

            var (added, inHistory, same, missing) = Restored(0, 0, 0, 0)
            for (note in notes) {
                val here = records.note(note.id)
                if (here != null) { if ((here.title != note.title || here.body != note.body) && keepVersion(note)) inHistory++ else same++; continue }
                val attachments = note.attachments.map { att ->
                    val to = fileOf(att)
                    val from = zip.getEntry(pathOf(att))
                    if (!to.exists() && from != null) copy(zip.getInputStream(from), to)
                    if (!to.exists()) { missing++; att } else Attachment(JsonObject(att.json + mapOf("uploaded" to JsonPrimitive(false), "driveItemId" to JsonPrimitive(""))))
                }
                records.put(listOf(note.copy(attachments = attachments)))
                added++
            }
            Restored(added, inHistory, same, missing)
        }
    } catch (e: ZipException) { throw NotABackup() } finally { reload() }
}
