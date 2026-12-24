package io.github.mabdulwahed.notati.data

import java.text.Collator
import java.util.Locale

private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("ar"))
val byName = Comparator<String> { a, b -> collator.compare(a, b) }

data class Branch(val folder: Folder, val depth: Int, val hasChildren: Boolean)

/** The folders under each one, null for the top. Those arranged by hand come first, in that order, then the others by name. */
fun childrenOf(folders: List<Folder>): Map<String?, List<Folder>> {
    val ids = folders.mapTo(HashSet()) { it.id }
    return folders.groupBy { f -> f.parentId?.takeIf { it in ids } }
        .mapValues { (_, list) -> list.sortedWith(compareBy<Folder> { it.order ?: Int.MAX_VALUE }.thenBy(byName) { it.name }) }
}

/** The tree from the top down, without what is in folded folders. */
fun flatten(folders: List<Folder>, folded: Set<String> = emptySet()): List<Branch> {
    val children = childrenOf(folders)
    fun walk(parent: String?, depth: Int): List<Branch> = children[parent].orEmpty().flatMap { f ->
        listOf(Branch(f, depth, !children[f.id].isNullOrEmpty())) + if (f.id in folded) emptyList() else walk(f.id, depth + 1)
    }
    return walk(null, 0)
}

/** The folders that hold this one, from the top. */
fun ancestors(id: String, folders: List<Folder>): List<Folder> {
    val byId = folders.associateBy { it.id }
    val out = ArrayDeque<Folder>()
    var at = byId[byId[id]?.parentId]
    while (at != null && at !in out && at.id != id) { out.addFirst(at); at = byId[at.parentId] }
    return out
}
