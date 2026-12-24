package io.github.mabdulwahed.notati

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.sameHtml
import io.github.mabdulwahed.notati.text.write
import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** A note as the web version stores it. Fields this app does not know stay in `json`, and are written back. */
class Note(val json: JsonObject) {
    val id = string("id")
    val title = string("title")
    val body = string("body")
    val text = string("text")
    val updatedAt = string("updatedAt")
    val pinned = json["pinned"]?.jsonPrimitive?.booleanOrNull ?: false
    val trashed = json["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
    val attachments: List<Attachment> = (json["attachments"] as? JsonArray).orEmpty().map { Attachment(it.jsonObject) }

    private fun string(key: String) = (json[key] as? JsonPrimitive)?.contentOrNull ?: ""
    fun with(vararg changes: Pair<String, JsonElement>) = Note(JsonObject(json + changes))

    companion object {
        fun new(title: String = "", body: String = ""): Note {
            val now = Instant.now().toString()
            return Note(buildJsonObject {
                put("id", UUID.randomUUID().toString()); put("title", title); put("body", body); put("text", parseHtml(body).write().text)
                put("folderId", JsonNull); put("color", "default"); put("pinned", false); put("archived", false); put("trashed", false); put("trashedAt", JsonNull)
                putJsonArray("labels") {}; putJsonArray("attachments") {}; put("createdAt", now); put("updatedAt", now)
            })
        }
    }
}

class Attachment(val json: JsonObject) {
    val id = json.getValue("id").jsonPrimitive.content
    val name = json["name"]?.jsonPrimitive?.content ?: "file"
    val type = json["type"]?.jsonPrimitive?.content ?: "file"
    val mime = json["mime"]?.jsonPrimitive?.content ?: "application/octet-stream"
    val size = json["size"]?.jsonPrimitive?.longOrNull ?: 0
    val isPicture get() = type == "image"
}

data class Imported(val notes: Int, val files: Int, val same: Int, val different: List<String>)
class NotABackup : Exception()

/** The notes of the trial, in files of this app alone. Room takes its place in the next step. */
class Store(private val folder: File) {
    var notes by mutableStateOf<List<Note>>(emptyList())
        private set
    private val io = Executors.newSingleThreadExecutor()
    private val file = File(folder, "notes.json")

    init {
        if (file.exists()) notes = Json.parseToJsonElement(file.readText()).jsonArray.map { Note(it.jsonObject) }
    }

    fun save(note: Note) {
        notes = notes.filter { it.id != note.id } + note
        write()
    }

    private fun write() {
        val all = notes
        io.execute {
            val part = File(folder, "notes.part")
            part.writeText(JsonArray(all.map { it.json }).toString())
            if (!part.renameTo(file)) Log.e("Store", "notes were not saved")
        }
    }

    fun fileOf(att: Attachment) = File(folder, "files/${att.id}/${safeName(att.name)}")
    private fun safeName(name: String) = name.replace(Regex("""[\\/:*?"<>|%#\u0000-\u001f]"""), "_").trimStart('.').takeLast(80).ifEmpty { "file" }

    /** Copies a picked file into the app. */
    fun add(resolver: ContentResolver, uri: Uri): Attachment {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        fun record(size: Long) = Attachment(buildJsonObject {
            put("id", UUID.randomUUID().toString()); put("name", name)
            put("type", if (mime.startsWith("image/")) "image" else if (mime.startsWith("video/")) "video" else "file")
            put("mime", mime); put("size", size); put("driveItemId", ""); put("uploaded", false); put("hasThumb", false)
        })
        val att = record(0)
        val to = fileOf(att)
        resolver.openInputStream(uri)!!.use { copy(it, to) }
        return Attachment(JsonObject(att.json + ("size" to JsonPrimitive(to.length()))))
    }

    private fun copy(from: InputStream, to: File) {
        to.parentFile!!.mkdirs()
        to.outputStream().use { from.copyTo(it) }
    }

    /**
     * Copies the notes of a backup in place of those that came from an earlier one, and looks at each body: what this app would write
     * has to say the same as what the web editor wrote.
     */
    fun import(zip: File): Imported {
        val data: JsonObject
        val incoming: List<Note>
        var files = 0
        try {
            ZipFile(zip).use { z ->
                val entry = z.getEntry("notati.json") ?: throw NotABackup()
                data = Json.parseToJsonElement(z.getInputStream(entry).bufferedReader().readText()).jsonObject
                if (data["app"]?.jsonPrimitive?.content != "notati") throw NotABackup()
                incoming = data.getValue("notes").jsonArray.map { Note(it.jsonObject) }
                for (att in incoming.flatMap { it.attachments }.distinctBy { it.id }) {
                    val from = z.getEntry("files/${att.id}/" + att.name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_")) ?: continue
                    copy(z.getInputStream(from), fileOf(att))
                    files++
                }
            }
        } catch (e: ZipException) { throw NotABackup() } catch (e: IllegalArgumentException) { throw NotABackup() } catch (e: NoSuchElementException) { throw NotABackup() }
        val different = incoming.filter { note ->
            val pictures = note.attachments.filter { it.isPicture }.map { it.id }.toSet()
            // An empty body is written as one empty paragraph, as the web editor does too.
            note.body.isNotEmpty() && !sameHtml(note.body, parseHtml(note.body) { it in pictures }.write().html)
        }.map { it.title.ifBlank { it.text.take(40) } }
        val ids = incoming.map { it.id }.toSet()
        notes = notes.filter { it.id !in ids } + incoming
        write()
        return Imported(incoming.size, files, incoming.size - different.size, different)
    }
}
