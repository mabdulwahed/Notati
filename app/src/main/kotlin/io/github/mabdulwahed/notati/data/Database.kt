package io.github.mabdulwahed.notati.data

import androidx.room.*
import androidx.room.Database
import kotlinx.serialization.json.*

class Converters {
    @TypeConverter fun fromTexts(list: List<String>) = JsonArray(list.map(::JsonPrimitive)).toString()
    @TypeConverter fun toTexts(s: String): List<String> = Json.parseToJsonElement(s).jsonArray.map { it.jsonPrimitive.content }
    @TypeConverter fun fromAttachments(list: List<Attachment>) = JsonArray(list.map { it.json }).toString()
    @TypeConverter fun toAttachments(s: String): List<Attachment> = Json.parseToJsonElement(s).jsonArray.map { Attachment(it.jsonObject) }
    @TypeConverter fun fromJson(json: JsonObject) = json.toString()
    @TypeConverter fun toJson(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
}

/** A note, folder or label that was deleted here for good. Without this, one that is not here is only missing, and OneDrive keeps it. */
@Entity(tableName = "gone") data class Gone(@PrimaryKey val id: String)

/** Called on the store's own thread, one after another. */
@Dao
interface Records {
    @Query("SELECT id FROM notes") fun noteIds(): List<String>
    @Query("SELECT * FROM notes WHERE id = :id") fun note(id: String): Note?
    @Upsert fun put(notes: List<Note>)
    @Query("DELETE FROM notes WHERE id IN (:ids)") fun deleteNotes(ids: List<String>)

    @Query("SELECT * FROM folders") fun folders(): List<Folder>
    @Upsert fun putFolders(folders: List<Folder>)
    @Query("DELETE FROM folders WHERE id = :id") fun deleteFolder(id: String)

    @Query("SELECT * FROM labels") fun labels(): List<Label>
    @Upsert fun putLabels(labels: List<Label>)
    @Query("DELETE FROM labels WHERE id = :id") fun deleteLabel(id: String)

    /** Newest first. */
    @Query("SELECT * FROM versions WHERE noteId = :noteId ORDER BY at DESC") fun versions(noteId: String): List<Version>
    @Insert fun add(version: Version)
    @Query("DELETE FROM versions WHERE id IN (:ids)") fun deleteVersions(ids: List<String>)
    @Query("DELETE FROM versions WHERE noteId IN (:noteIds)") fun deleteVersionsOf(noteIds: List<String>)

    @Query("SELECT id FROM gone") fun gone(): List<String>
    @Upsert fun putGone(ids: List<Gone>)
    @Query("DELETE FROM gone WHERE id IN (:ids)") fun dropGone(ids: List<String>)
}

@Database(entities = [Note::class, Folder::class, Label::class, Version::class, Gone::class], version = 2, autoMigrations = [AutoMigration(1, 2)])
@TypeConverters(Converters::class)
abstract class NotesDatabase : RoomDatabase() { abstract fun records(): Records }
