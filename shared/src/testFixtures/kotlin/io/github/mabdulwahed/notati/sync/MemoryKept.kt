package io.github.mabdulwahed.notati.sync

class MemoryKept(vararg words: Pair<String, String>) : Kept {
    private val all = java.util.concurrent.ConcurrentHashMap(words.toMap())
    override fun get(key: String) = all[key]
    override fun put(vararg changes: Pair<String, String?>) { for ((key, value) in changes) if (value == null) all.remove(key) else all[key] = value }
    val keys get() = all.keys.toSet()
}
