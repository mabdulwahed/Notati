package io.github.mabdulwahed.notati.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mabdulwahed.notati.text.insertPictures
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.write
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Files on their way into notes. Copying a long video takes a while, and goes on when the note's page is closed. */
class Incoming(private val store: Store, private val scope: CoroutineScope) {
    /** How many are on their way, by the ids of their notes. */
    private var coming by mutableStateOf<Map<String, Int>>(emptyMap())
    fun isFor(note: String) = note in coming

    /** Takes the files if their note is open. The open page would write over a note that is changed behind it. */
    var intoOpenNote: ((String, List<Attachment>) -> Boolean)? = null

    /** `copy` brings the files into the app, with null for one that failed. `done` hears whether all came. */
    fun bring(note: String, copy: () -> List<Attachment?>, done: (Boolean) -> Unit) {
        coming = coming + (note to (coming[note] ?: 0) + 1)
        scope.launch {
            val all = withContext(Dispatchers.IO) { runCatching(copy).getOrDefault(listOf(null)) }
            val left = coming.getValue(note) - 1
            coming = if (left == 0) coming - note else coming + (note to left)
            val good = all.filterNotNull()
            if (intoOpenNote?.invoke(note, good) != true) put(note, good)
            done(good.size == all.size)
        }
    }

    private fun put(id: String, files: List<Attachment>) {
        val note = store.note(id) ?: return store.deleteFiles(files) // deleted meanwhile
        if (files.isEmpty()) { if (note.isEmpty) store.deleteForever(listOf(note)); return } // it was kept only for them
        val pictures = files.filter { it.isPicture }.map { it.id }
        val next = note.copy(attachments = note.attachments + files)
        store.save(if (pictures.isEmpty()) next else parseHtml(note.body).let { it.insertPictures(pictures, it.text.length).doc.write() }.let { next.copy(body = it.html, text = it.text) })
    }
}
