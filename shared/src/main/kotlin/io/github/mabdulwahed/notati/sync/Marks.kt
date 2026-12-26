package io.github.mabdulwahed.notati.sync

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A note as OneDrive has it. The one here has changed since if its hash is another. */
@Entity(tableName = "notes") data class NoteMark(@PrimaryKey val id: String, val itemId: String, val eTag: String, val hash: String)
/** An attachment that is in OneDrive. */
@Entity(tableName = "files") data class FileMark(@PrimaryKey val id: String, val itemId: String)
@Entity(tableName = "meta") data class Meta(@PrimaryKey val name: String, val value: String)

/** What is known of OneDrive. */
interface Marks {
    fun notes(): List<NoteMark>
    fun note(id: String): NoteMark?
    fun put(mark: NoteMark)
    fun dropNote(id: String)
    fun files(): List<FileMark>
    fun put(marks: List<FileMark>)
    fun dropFile(id: String)
    fun meta(name: String): String?
    /** The names of the notes' last common states. */
    fun bases(): List<String>
    fun put(meta: Meta)
    fun putAll(metas: List<Meta>)
    fun dropMeta(name: String)
}

/** The database of the marks. It is apart from the notes, so that forgetting it touches none of them. Used by several threads. */
interface MarksShelf {
    fun marks(): Marks
    /** Forgets everything. */
    fun forget()
}
