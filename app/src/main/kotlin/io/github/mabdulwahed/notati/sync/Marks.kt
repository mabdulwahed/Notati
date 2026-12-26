package io.github.mabdulwahed.notati.sync

import androidx.room.*
import androidx.room.Database

@Dao
interface RoomMarks : Marks {
    @Query("SELECT * FROM notes") override fun notes(): List<NoteMark>
    @Query("SELECT * FROM notes WHERE id = :id") override fun note(id: String): NoteMark?
    @Upsert override fun put(mark: NoteMark)
    @Query("DELETE FROM notes WHERE id = :id") override fun dropNote(id: String)
    @Query("SELECT * FROM files") override fun files(): List<FileMark>
    @Upsert override fun put(marks: List<FileMark>)
    @Query("DELETE FROM files WHERE id = :id") override fun dropFile(id: String)
    @Query("SELECT value FROM meta WHERE name = :name") override fun meta(name: String): String?
    @Query("SELECT name FROM meta WHERE name LIKE 'base.%'") override fun bases(): List<String>
    @Upsert override fun put(meta: Meta)
    @Upsert override fun putAll(metas: List<Meta>)
    @Query("DELETE FROM meta WHERE name = :name") override fun dropMeta(name: String)
}

@Database(entities = [NoteMark::class, FileMark::class, Meta::class], version = 1)
abstract class MarksDatabase : RoomDatabase(), MarksShelf {
    abstract override fun marks(): RoomMarks
    override fun forget() = clearAllTables()
}
