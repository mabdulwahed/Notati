package io.github.mabdulwahed.notati.data

import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/** The link that a note without a title is all about, or null when it has other words. */
fun onlyLink(note: Note): Link? = if (note.title.isBlank() && !note.trashed && note.attachments.isEmpty() && note.text.trim().none(Char::isWhitespace)) linksOf(note).singleOrNull() else null

/**
 * Gives notes that were made of a link the title of its page. A note is asked about once, so a title that is taken out later stays out.
 * Those whose pages could not be reached wait for the next time the app is opened. Called on the main thread.
 */
class LinkTitles(
    private val store: Store, private val previews: Previews, private val prefs: SharedPreferences, private val scope: CoroutineScope,
    /** Stores what is written in a note that is open. */
    private val before: (String) -> Unit, private val name: (Link, Preview?) -> String,
) {
    private var waiting: Set<String>
        get() = prefs.getStringSet("untitled", null).orEmpty().toSet()
        set(ids) = prefs.edit { putStringSet("untitled", ids) }
    private var looking: Job? = null

    fun want(id: String) { waiting += id; look() }

    fun look() {
        if (!prefs.getBoolean("titledLinks", false)) {
            // The notes from before there were such titles
            waiting += store.notes.filter { onlyLink(it) != null }.map { it.id }
            prefs.edit { putBoolean("titledLinks", true) }
        }
        if (looking?.isActive == true) return
        looking = scope.launch {
            val tried = HashSet<String>()
            while (true) {
                val id = waiting.firstOrNull(tried::add) ?: break
                try { title(id); waiting -= id } catch (e: IOException) { Log.i("LinkTitles", "later", e) }
            }
        }
    }

    private suspend fun title(id: String) {
        fun untitled() = store.note(id)?.takeIf { it.title.isBlank() && !it.trashed }
        val link = untitled()?.let(::linksOf)?.firstOrNull() ?: return
        val page = try { previews.page(link) } catch (e: Refused) { null }
        before(id)
        untitled()?.takeIf { note -> linksOf(note).any { it.key == link.key } }?.let { store.rewrite(it.copy(title = name(link, page))) }
    }
}
