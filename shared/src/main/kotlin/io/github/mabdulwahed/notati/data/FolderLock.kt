package io.github.mabdulwahed.notati.data

import kotlinx.serialization.json.*
import java.time.Instant

// The lock of a folder goes with it to the other devices, and each opens it in its own way. It is kept as "lock": {"on", "at"} beside
// what the folder is called, with a time of its own: another device can rename the folder without having heard of the lock.
// Versions that do not know it write it back as it came.

private const val LOCK = "lock"

private class Told(json: JsonObject) {
    val on = (json["on"] as? JsonPrimitive)?.booleanOrNull ?: false
    val at: Instant = json.string("at")?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.EPOCH
}
private fun toldIn(folder: JsonObject) = (folder[LOCK] as? JsonObject)?.let(::Told)

/** Whether it was locked itself, and not only one that it is in. */
val Folder.isLocked get() = toldIn(extra)?.on ?: false

/** Always later than what was said before, also where a clock is wrong. */
internal fun Folder.lock(on: Boolean): Folder {
    val at = maxOf(Instant.now(), toldIn(extra)?.at?.plusMillis(1) ?: Instant.EPOCH)
    return copy(extra = JsonObject(extra + (LOCK to buildJsonObject { put("on", on); put("at", "$at") })))
}

/** The folder with the newest that either of the two says of its lock. One that says nothing of it does not open it, and of two at the same time the locked one counts. */
internal fun withLock(folder: JsonObject, other: JsonObject): JsonObject {
    val (a, b) = toldIn(folder) to (toldIn(other) ?: return folder)
    return if (a == null || b.at > a.at || b.at == a.at && b.on && !a.on) JsonObject(folder + (LOCK to other.getValue(LOCK))) else folder
}
internal fun Folder.withLockOf(other: Folder) = copy(extra = withLock(extra, other.extra))

/**
 * Before locks went along, each device kept its own, as the ids of folders. Those are given to the folders, as locked now: a folder that
 * was locked on one device is then locked on all, and is not opened by what another one says. Returns the ids that are safely
 * in the folders. Until then they still count.
 */
suspend fun Store.takeLocks(ids: Set<String>): Set<String> {
    val here = folders.filter { it.id in ids }
    if (here.isEmpty()) return emptySet()
    here.forEach { if (!it.isLocked) lock(it.id, true) }
    secure()
    return here.mapTo(HashSet()) { it.id }
}
