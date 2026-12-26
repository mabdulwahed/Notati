package io.github.mabdulwahed.notati.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.UUID

const val SAMPLE_ID = "00000000-0000-4000-8000-000000000001"
fun newKey() = UUID.randomUUID().toString()
fun now() = Instant.now().toString()

/**
 * The records are those of the web version, which OneDrive and backups hold as JSON. A field this app does not know stays in `extra`
 * and is written back as it came.
 */
@Immutable
@Entity(tableName = "notes")
data class Note(
    @PrimaryKey val id: String = newKey(),
    val title: String = "",
    val body: String = "",
    val text: String = "",
    /** Null is the inbox. */
    val folderId: String? = null,
    val color: String = "default",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val trashedAt: String? = null,
    val quick: Boolean = false,
    val labels: List<String> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val createdAt: String = now(),
    val updatedAt: String = createdAt,
    val deviceId: String = "",
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    val isEmpty get() = title.isBlank() && text.isBlank() && attachments.isEmpty() && reminder == null
    /** The note every new phone starts with. It is not worth sending until it is changed. */
    val isUntouchedSample get() = id == SAMPLE_ID && updatedAt == createdAt && !trashed
    val hasOpenTask get() = "data-checked=\"false\"" in body

    fun toJson() = buildJsonObject {
        put("id", id); put("title", title); put("body", body); put("text", text); put("folderId", folderId); put("color", color)
        put("pinned", pinned); put("archived", archived); put("trashed", trashed); put("trashedAt", trashedAt)
        putJsonArray("labels") { labels.forEach { add(it) } }
        putJsonArray("attachments") { attachments.forEach { add(it.json) } }
        put("createdAt", createdAt); put("updatedAt", updatedAt); put("deviceId", deviceId)
        if (quick) put("quick", true)
        extra.forEach { (k, v) -> put(k, v) }
    }

    companion object {
        private val KNOWN = setOf("id", "title", "body", "text", "folderId", "color", "pinned", "archived", "trashed", "trashedAt", "quick", "labels", "attachments", "createdAt", "updatedAt", "deviceId")
        fun of(json: JsonObject): Note {
            val created = json.string("createdAt") ?: now()
            return Note(
                json.getValue("id").jsonPrimitive.content, json.string("title") ?: "", json.string("body") ?: "", json.string("text") ?: "", json.string("folderId"),
                json.string("color") ?: "default", json.flag("pinned"), json.flag("archived"), json.flag("trashed"), json.string("trashedAt"), json.flag("quick"),
                (json["labels"] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }, (json["attachments"] as? JsonArray).orEmpty().map { Attachment(it.jsonObject) },
                created, json.string("updatedAt") ?: created, json.string("deviceId") ?: "", json.without(KNOWN),
            )
        }
    }
}

@Immutable
data class Attachment(val json: JsonObject) {
    val id get() = json.getValue("id").jsonPrimitive.content
    val name get() = json.string("name") ?: "file"
    /** "image", "video" or "file". */
    val type get() = json.string("type") ?: "file"
    val mime get() = json.string("mime") ?: "application/octet-stream"
    val size get() = json["size"]?.jsonPrimitive?.longOrNull ?: 0
    val isPicture get() = type == "image"
    /** Made here, and can be drawn on again. */
    val isDrawing get() = json.flag("drawing")
    /** Where it is in OneDrive, or null. */
    val driveItemId get() = json.string("driveItemId")?.ifEmpty { null }
    val uploaded get() = json.flag("uploaded")
    /** Waits for Wi-Fi, if that is chosen. */
    val isLarge get() = type == "video" || size > 10 * 1024 * 1024
    fun placed(itemId: String?) = Attachment(JsonObject(json + mapOf("uploaded" to JsonPrimitive(itemId != null), "driveItemId" to JsonPrimitive(itemId.orEmpty()))))
    val isSound get() = mime.startsWith("audio/")
}

@Immutable
@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey val id: String = newKey(),
    val name: String,
    val parentId: String? = null,
    val order: Int? = null,
    /** The name of an icon of this app. The web version shows a cover instead, which stays in `extra`. */
    val icon: String? = null,
    val updatedAt: String = now(),
    val extra: JsonObject = JsonObject(emptyMap()),
) {
    fun toJson() = buildJsonObject {
        put("id", id); put("name", name); put("parentId", parentId); order?.let { put("order", it) }; icon?.let { put("icon", it) }; put("updatedAt", updatedAt)
        extra.forEach { (k, v) -> put(k, v) }
    }
    companion object {
        private val KNOWN = setOf("id", "name", "parentId", "order", "icon", "updatedAt")
        fun of(json: JsonObject) = Folder(
            json.getValue("id").jsonPrimitive.content, json.string("name") ?: "", json.string("parentId"), json["order"]?.jsonPrimitive?.intOrNull,
            json.string("icon"), json.string("updatedAt") ?: now(), json.without(KNOWN),
        )
    }
}

@Immutable
@Entity(tableName = "labels")
data class Label(@PrimaryKey val id: String = newKey(), val name: String, val color: String = "gray", val updatedAt: String = now(), val extra: JsonObject = JsonObject(emptyMap())) {
    fun toJson() = buildJsonObject { put("id", id); put("name", name); put("color", color); put("updatedAt", updatedAt); extra.forEach { (k, v) -> put(k, v) } }
    companion object {
        private val KNOWN = setOf("id", "name", "color", "updatedAt")
        fun of(json: JsonObject) = Label(json.getValue("id").jsonPrimitive.content, json.string("name") ?: "", json.string("color") ?: "gray", json.string("updatedAt") ?: now(), json.without(KNOWN))
    }
}

/** A note, folder or label that was deleted here for good. Without this, one that is not here is only missing, and OneDrive keeps it. */
@Entity(tableName = "gone") data class Gone(@PrimaryKey val id: String)

/** An earlier text of a note, on this device only. */
@Entity(tableName = "versions", indices = [Index("noteId")])
data class Version(@PrimaryKey val id: String = newKey(), val noteId: String, val at: String, val title: String, val body: String, val text: String)

fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.flag(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
private fun JsonObject.without(keys: Set<String>) = JsonObject(filterKeys { it !in keys })
