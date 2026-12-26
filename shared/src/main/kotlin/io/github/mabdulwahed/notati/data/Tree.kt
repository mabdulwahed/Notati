package io.github.mabdulwahed.notati.data

import java.text.Collator
import java.util.Locale

/** Android's is that of ICU, with Arabic names before English ones. Java's own is another, so the app for Windows puts ICU's here. */
var collator: Comparator<Any> = Collator.getInstance(Locale.forLanguageTag("ar"))
val byName = Comparator<String> { a, b -> collator.compare(a, b) }

data class Branch(val folder: Folder, val depth: Int, val hasChildren: Boolean)

/**
 * The folders under each one, null for the top. Those arranged by hand come first, in that order, then the others by name.
 * Two devices can each move one folder into the other. Both are then at the top, where they can be seen.
 */
fun childrenOf(folders: List<Folder>): Map<String?, List<Folder>> {
    val byId = folders.associateBy { it.id }
    fun inItself(f: Folder): Boolean {
        val seen = HashSet<String>()
        var at = byId[f.parentId]
        while (at != null && at.id != f.id && seen.add(at.id)) at = byId[at.parentId]
        return at?.id == f.id
    }
    return folders.groupBy { f -> f.parentId?.takeIf { it in byId && !inItself(f) } }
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

/** The folders that this one can be put in: not itself, nor what is in it. */
fun roomFor(folder: Folder, folders: List<Folder>): List<Branch> {
    val inside = childrenOf(folders)
    fun under(id: String): Set<String> = inside[id].orEmpty().flatMapTo(mutableSetOf(id)) { under(it.id) }
    val own = under(folder.id)
    return flatten(folders).filter { it.folder.id !in own }
}

/** The folders that hold this one, from the top. */
fun ancestors(id: String, folders: List<Folder>): List<Folder> {
    val byId = folders.associateBy { it.id }
    val out = ArrayDeque<Folder>()
    var at = byId[byId[id]?.parentId]
    while (at != null && at !in out && at.id != id) { out.addFirst(at); at = byId[at.parentId] }
    return out
}

/** These folders with all that is in them. */
fun within(ids: Collection<String>, folders: List<Folder>): Set<String> {
    if (ids.isEmpty()) return emptySet()
    val inside = childrenOf(folders)
    val all = HashSet<String>()
    fun add(id: String) { if (all.add(id)) inside[id].orEmpty().forEach { add(it.id) } }
    folders.forEach { if (it.id in ids) add(it.id) }
    return all
}
