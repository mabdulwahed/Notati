package io.github.mabdulwahed.notati.sync

import androidx.room.*
import androidx.room.Database

/** A note as OneDrive has it. The one on the phone has changed since if its hash is another. */
@Entity(tableName = "notes") data class NoteMark(@PrimaryKey val id: String, val itemId: String, val eTag: String, val hash: String)
/** An attachment that is in OneDrive. */
@Entity(tableName = "files") data class FileMark(@PrimaryKey val id: String, val itemId: String)
@Entity(tableName = "meta") data class Meta(@PrimaryKey val name: String, val value: String)

@Dao
interface Marks {
    @Query("SELECT * FROM notes") fun notes(): List<NoteMark>
    @Query("SELECT * FROM notes WHERE id = :id") fun note(id: String): NoteMark?
    @Upsert fun put(mark: NoteMark)
    @Query("DELETE FROM notes WHERE id = :id") fun dropNote(id: String)
    @Query("SELECT * FROM files") fun files(): List<FileMark>
    @Upsert fun put(marks: List<FileMark>)
    @Query("DELETE FROM files WHERE id = :id") fun dropFile(id: String)
    @Query("SELECT value FROM meta WHERE name = :name") fun meta(name: String): String?
    @Query("SELECT name FROM meta WHERE name LIKE 'base.%'") fun bases(): List<String>
    @Upsert fun put(meta: Meta)
    @Upsert fun putAll(metas: List<Meta>)
    @Query("DELETE FROM meta WHERE name = :name") fun dropMeta(name: String)
}

/** What is known of OneDrive. It is apart from the notes, so that forgetting it touches none of them. */
@Database(entities = [NoteMark::class, FileMark::class, Meta::class], version = 1)
abstract class MarksDatabase : RoomDatabase() { abstract fun marks(): Marks }
