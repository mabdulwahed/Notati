package io.github.mabdulwahed.notati.sync

import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException

/** OneDrive in memory: every change has a number, and a link is the number it was given at. */
class FakeDrive : Drive {
    class Held(val path: String, val bytes: ByteArray, val eTag: String, val at: Int)
    val files = LinkedHashMap<String, Held>()
    private val gone = LinkedHashMap<String, Int>()
    private var count = 0
    private var ids = 0
    var expired = false
    var offline = false
    /** How long an answer takes. */
    var slow = 0L
    fun spoil(path: String, text: String) { put(path, text.toByteArray()) }
    var beforeWrite: (String) -> Unit = {}
    val calls = ArrayList<String>()

    private fun item(id: String, h: Held) = Item(id, h.path.substringAfterLast('/'), h.eTag)
    private fun check() { if (offline) throw IOException("offline") }
    private fun put(path: String, bytes: ByteArray): Item {
        val id = files.entries.find { it.value.path == path }?.key ?: "item${++ids}"
        files[id] = Held(path, bytes, "tag${++count}", count)
        return item(id, files.getValue(id))
    }
    override fun changes(link: String?): Pair<List<Item>, String> {
        check()
        if (link != null && expired) { expired = false; throw DriveError(410, "too old") }
        val from = link?.toInt() ?: 0
        return (files.filter { it.value.at > from }.map { item(it.key, it.value) } + (if (link == null) emptyList() else gone.filter { it.value > from }.map { Item(it.key, deleted = true) })) to "$count"
    }
    override fun read(id: String): JsonObject { check(); Thread.sleep(slow); return jsonOf((files[id] ?: throw DriveError(404, "")).bytes.decodeToString()) }
    override fun readAt(path: String) = files.entries.find { it.value.path == path }?.let { item(it.key, it.value) to read(it.key) }
    override fun write(path: String, json: JsonObject, eTag: String?): Item {
        check(); beforeWrite(path); calls += "write $path"
        val old = files.values.find { it.path == path }
        if (eTag != null && old?.eTag != eTag) throw DriveError(412, "changed")
        return put(path, json.toString().toByteArray()).also { if (lost) throw java.net.SocketTimeoutException("no answer") }
    }
    /** Whether what is written arrives, but its answer does not. */
    var lost = false
    /** What happens after the first piece of a file. */
    var afterPiece: () -> Unit = {}
    /** The answer for a file that is not taken. */
    var refuse: (String) -> Int? = { null }
    override fun upload(path: String, file: File, mime: String, session: Drive.Session, onProgress: (Float) -> Unit): Item { check(); refuse(path)?.let { calls += "refused $path"; throw DriveError(it, "no") }; onProgress(0f); afterPiece(); onProgress(.5f); folders[path.split('/')[1]] = java.time.Instant.now(); calls += "upload $path"; return put(path, file.readBytes()) }
    override fun download(id: String, to: File) { calls += "download $id"; Thread.sleep(slow); to.parentFile!!.mkdirs(); to.writeBytes((files[id] ?: throw DriveError(404, "")).bytes) }
    override fun sizeOf(id: String): Long? { check(); return files[id]?.bytes?.size?.toLong() }
    override var time: java.time.Instant? = null
    override fun duplicate(path: String, to: String) { check(); put(to, files.values.single { it.path == path }.bytes) }
    var beforeRemove: () -> Unit = {}
    override fun remove(id: String, eTag: String?) { check(); beforeRemove(); if (eTag != null && files[id].let { it != null && it.eTag != eTag }) throw DriveError(412, "changed"); if (id.startsWith("folder/")) { folders -= id.substringAfter('/'); return }; if (files.remove(id) != null) gone[id] = ++count }
    /** Folders that were made, with their time. A real drive keeps them when their files go. */
    val folders = LinkedHashMap<String, java.time.Instant>()
    override fun emptyFolders(path: String) = folders.filter { (name) -> files.values.none { it.path.startsWith("$path/$name/") } }.map { EmptyFolder("folder/${it.key}", it.key, it.value) }
    fun wipe() { files.keys.toList().forEach(::remove) }
}
