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

private const val PART = 200_000
private fun inParts(read: (Int, Int) -> String?) = buildString {
    var from = 1
    while (true) { val part = read(from, PART); if (part.isNullOrEmpty()) break; append(part); from += PART }
}

@Dao
interface RoomRecords : Records {
    @Query("SELECT id FROM notes") override fun noteIds(): List<String>
    @Query("SELECT * FROM notes WHERE id = :id") fun wholeNote(id: String): Note?
    @Query("SELECT id, title, '' AS body, '' AS text, folderId, color, pinned, archived, trashed, trashedAt, quick, labels, attachments, createdAt, updatedAt, deviceId, extra FROM notes WHERE id = :id") fun noteWithoutText(id: String): Note?
    @Query("SELECT substr(body, :from, :most) FROM notes WHERE id = :id") fun bodyOfNote(id: String, from: Int, most: Int): String?
    @Query("SELECT substr(text, :from, :most) FROM notes WHERE id = :id") fun textOfNote(id: String, from: Int, most: Int): String?

    /** Android hands over at most 2 MB at a time, so a very long note is read in parts. */
    override fun note(id: String): Note? = try { wholeNote(id) } catch (e: Exception) {
        noteWithoutText(id)?.copy(body = inParts { from, most -> bodyOfNote(id, from, most) }, text = inParts { from, most -> textOfNote(id, from, most) })
    }
    @Upsert override fun put(notes: List<Note>)
    @Query("DELETE FROM notes WHERE id IN (:ids)") override fun deleteNotes(ids: List<String>)

    @Query("SELECT * FROM folders") override fun folders(): List<Folder>
    @Upsert override fun putFolders(folders: List<Folder>)
    @Query("DELETE FROM folders WHERE id = :id") override fun deleteFolder(id: String)

    @Query("SELECT * FROM labels") override fun labels(): List<Label>
    @Upsert override fun putLabels(labels: List<Label>)
    @Query("DELETE FROM labels WHERE id = :id") override fun deleteLabel(id: String)

    @Query("SELECT id FROM versions WHERE noteId = :noteId ORDER BY at DESC") override fun versionIds(noteId: String): List<String>
    @Query("SELECT MAX(at) FROM versions WHERE noteId = :noteId") override fun lastVersionAt(noteId: String): String?
    @Query("SELECT EXISTS (SELECT 1 FROM versions WHERE noteId = :noteId AND title = :title AND body = :body)") override fun hasVersion(noteId: String, title: String, body: String): Boolean
    @Query("SELECT * FROM versions WHERE id = :id") fun wholeVersion(id: String): Version?
    @Query("SELECT id, noteId, at, title, '' AS body, '' AS text FROM versions WHERE id = :id") fun versionWithoutText(id: String): Version?
    @Query("SELECT substr(body, :from, :most) FROM versions WHERE id = :id") fun bodyOfVersion(id: String, from: Int, most: Int): String?
    @Query("SELECT substr(text, :from, :most) FROM versions WHERE id = :id") fun textOfVersion(id: String, from: Int, most: Int): String?
    override fun versions(noteId: String): List<Version> = versionIds(noteId).mapNotNull { id ->
        try { wholeVersion(id) } catch (e: Exception) {
            versionWithoutText(id)?.copy(body = inParts { from, most -> bodyOfVersion(id, from, most) }, text = inParts { from, most -> textOfVersion(id, from, most) })
        }
    }
    @Query("SELECT EXISTS (SELECT 1 FROM versions WHERE instr(body, :part) > 0)") override fun inVersions(part: String): Boolean
    @Insert override fun add(version: Version)
    @Query("DELETE FROM versions WHERE id IN (:ids)") override fun deleteVersions(ids: List<String>)
    @Query("DELETE FROM versions WHERE noteId IN (:noteIds)") override fun deleteVersionsOf(noteIds: List<String>)

    @Query("SELECT id FROM gone") override fun gone(): List<String>
    @Upsert override fun putGone(ids: List<Gone>)
    @Query("DELETE FROM gone WHERE id IN (:ids)") override fun dropGone(ids: List<String>)
}

@Database(entities = [Note::class, Folder::class, Label::class, Version::class, Gone::class], version = 2, autoMigrations = [AutoMigration(1, 2)])
@TypeConverters(Converters::class)
abstract class NotesDatabase : RoomDatabase(), Shelf {
    abstract override fun records(): RoomRecords
    override fun together(work: () -> Unit) = runInTransaction(work)
}
