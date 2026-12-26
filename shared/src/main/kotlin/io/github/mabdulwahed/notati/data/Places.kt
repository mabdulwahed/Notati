package io.github.mabdulwahed.notati.data

/** A set of notes to look at. Its text form is what is kept when Android closes the app. */
sealed interface Place {
    val key: String
    data object All : Place { override val key = "all" }
    data object Inbox : Place { override val key = "inbox" }
    data object Quick : Place { override val key = "quick" }
    data object Todo : Place { override val key = "todo" }
    data object Archive : Place { override val key = "archive" }
    data object Trash : Place { override val key = "trash" }
    data class InFolder(val id: String) : Place { override val key = "folder:$id" }
    data class WithLabel(val id: String) : Place { override val key = "label:$id" }

    companion object {
        fun of(key: String): Place = listOf(All, Inbox, Quick, Todo, Archive, Trash).find { it.key == key }
            ?: if (key.startsWith("label:")) WithLabel(key.substringAfter(':')) else InFolder(key.substringAfter(':'))
    }
}

fun List<Note>.inPlace(place: Place, all: List<Folder>): List<Note> {
    val folders = all.mapTo(HashSet()) { it.id }
    return filter { n ->
        when (place) {
            Place.Trash -> n.trashed
            Place.Archive -> !n.trashed && n.archived
            is Place.WithLabel -> !n.trashed && place.id in n.labels
            Place.All -> !n.trashed && !n.archived
            Place.Inbox -> !n.trashed && !n.archived && n.folderId !in folders
            Place.Quick -> !n.trashed && !n.archived && n.quick
            Place.Todo -> !n.trashed && !n.archived && n.hasOpenTask
            is Place.InFolder -> !n.trashed && !n.archived && n.folderId == place.id
        }
    }
}

/** How many of the notes each folder holds, with those of the folders in it. */
fun countByFolder(notes: List<Note>, folders: List<Folder>): Map<String, Int> {
    val own = notes.groupingBy { it.folderId }.eachCount()
    val children = childrenOf(folders)
    val counts = HashMap<String, Int>()
    fun count(id: String): Int = ((own[id] ?: 0) + children[id].orEmpty().sumOf { count(it.id) }).also { counts[id] = it }
    children[null].orEmpty().forEach { count(it.id) }
    return counts
}
