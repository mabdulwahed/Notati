package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Untitled
import io.github.mabdulwahed.notati.data.byName
import io.github.mabdulwahed.notati.data.newKey
import io.github.mabdulwahed.notati.data.string
import kotlinx.serialization.json.*
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.reflect.KProperty

enum class Sort(val label: String, val order: Comparator<Note>) {
    UPDATED("sort_updated", compareByDescending { it.updatedAt }),
    NEWEST("sort_newest", compareByDescending { it.createdAt }),
    OLDEST("sort_oldest", compareBy { it.createdAt }),
    TITLE("sort_title", compareBy(byName) { it.title.ifBlank { it.text } }),
}

/** What the app shows when it opens. */
enum class Start(val icon: String, val label: String) { ALL("notebook_text", "all_notes"), LAST("history", "start_last") }

/** How text looks: in Windows' font or in Inter with IBM Plex Sans Arabic, and the size of each language in percent. */
data class TextLook(val paired: Boolean = true, val arabic: Int = 100, val english: Int = 100) {
    fun size(rtl: Boolean) = if (rtl) arabic else english
    companion object { val SIZES = 80..160 }
}

/** What is chosen on this computer alone, in a file beside the notes. */
class Prefs(private val file: File) {
    private val kept = LinkedHashMap<String, JsonElement>(runCatching { Json.parseToJsonElement(file.readText()).jsonObject }.getOrNull().orEmpty())

    private fun write() {
        try { writeWhole(file, JsonObject(kept).toString().toByteArray()) } catch (e: java.io.IOException) { Logger.getLogger("Prefs").log(Level.WARNING, "a choice was not saved", e) }
    }

    /** A choice that is written as soon as it is made. */
    private inner class Kept<T>(private val key: String, private val to: (T) -> JsonElement, from: (JsonElement?) -> T) {
        private var value by mutableStateOf(runCatching { from(kept[key]) }.getOrElse { from(null) })
        operator fun getValue(owner: Any?, property: KProperty<*>) = value
        operator fun setValue(owner: Any?, property: KProperty<*>, now: T) { if (now == value) return; value = now; kept[key] = to(now); write() }
    }
    private fun flag(key: String, usual: Boolean) = Kept(key, { JsonPrimitive(it) }) { it?.jsonPrimitive?.boolean ?: usual }
    private fun number(key: String, usual: Int) = Kept(key, { JsonPrimitive(it) }) { it?.jsonPrimitive?.int ?: usual }
    private fun word(key: String) = Kept<String?>(key, { JsonPrimitive(it) }) { it?.jsonPrimitive?.contentOrNull }
    private fun words(key: String) = Kept(key, { list -> JsonArray(list.map(::JsonPrimitive)) }) { all -> all?.jsonArray.orEmpty().map { it.jsonPrimitive.content } }

    val deviceId: String = JsonObject(kept).string("deviceId") ?: newKey().also { kept["deviceId"] = JsonPrimitive(it); write() }

    /** Null follows Windows. */
    var dark: Boolean? by Kept("dark", { JsonPrimitive(it) }) { it?.jsonPrimitive?.booleanOrNull }
    /** Arabic until English is chosen, also on a computer in English. */
    var english by flag("english", false)
    private var paired by flag("pairedFont", true)
    private var arabicSize by number("arabicSize", 100)
    private var englishSize by number("englishSize", 100)
    var text: TextLook
        get() = TextLook(paired, arabicSize, englishSize)
        set(to) { paired = to.paired; arabicSize = to.arabic; englishSize = to.english }

    private var sortName by word("sort")
    var sort: Sort
        get() = Sort.entries.find { it.name == sortName } ?: Sort.UPDATED
        set(to) { sortName = to.name }
    private var startName by word("start")
    var start: Start
        get() = Start.entries.find { it.name == startName } ?: Start.ALL
        set(to) { startName = to.name }
    var openedNote by word("openedNote")

    /** Folded folders. */
    var folded by words("folded")
    /** The places shown as a grid. */
    var grids by words("grids")
    /** Labels in the order they were last put on a note, for suggesting them. */
    var recentLabels by words("recentLabels")
    fun usedLabel(id: String) { recentLabels = (listOf(id) + (recentLabels - id)).take(20) }

    /** The inbox is no folder of its own, so what it is called and its icon are kept here. Null is as the app has them. */
    var inboxName by word("inboxName")
    var inboxIcon by word("inboxIcon")
    /** Where notes go that are made outside a folder. Null is the inbox. */
    var newFolder by word("newFolder")

    /** The lock: of the whole app, of the folders that had one before it went along to other devices, and how many minutes after leaving it closes. */
    var lockApp by flag("lockApp", false)
    var lockedFolders by words("lockedFolders")
    var lockAfter by number("lockAfter", 5)

    /** Whether a newer version is told of, and the one that was put off. */
    var tellVersions by flag("tellVersions", true)
    var versionLater by word("versionLater")

    /** What `LinkTitles` remembers. Notes from before the computer had them were named on the phone. */
    val untitled = object : Untitled {
        private var ids by words("untitled")
        override var waiting: Set<String> get() = ids.toSet(); set(to) { ids = to.toList() }
        override var old: Boolean get() = true; set(_) = Unit
    }

    /** Where the window was: left, top, width, height, and "max" if it filled the screen. */
    var window by words("window")
    /** The size of a note's own window: width, height, and "max", which it is until it is made smaller. */
    var noteWindow by words("noteWindow")

    /** The widths of the columns, once they were changed by hand. 0 is as wide as fits the window. */
    var sideWidth by number("sideWidth", 0)
    var listWidth by number("listWidth", 0)
    /** Of the note beside a grid. */
    var besideWidth by number("besideWidth", 0)
}

fun <T> List<T>.toggled(item: T) = if (item in this) this - item else this + item
