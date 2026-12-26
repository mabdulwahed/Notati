package io.github.mabdulwahed.notati.sync

import io.github.mabdulwahed.notati.data.string
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.time.format.DateTimeFormatter

/** A file in the app's folder. `eTag` changes with every change of it. */
data class Item(val id: String, val name: String = "", val eTag: String = "", val isFile: Boolean = true, val deleted: Boolean = false)

/** A folder with nothing in it, and when it was last changed. */
class EmptyFolder(val id: String, val name: String, val changed: Instant)

/** `wait` is how many seconds OneDrive asks to be left alone, if it said so. */
class DriveError(val status: Int, message: String, val wait: Long = 0) : IOException(message)

/** A file there is not one that this app writes, as when it was cut off or changed by hand. */
class Unreadable(cause: Exception? = null) : IOException("not readable", cause)
fun jsonOf(text: String): JsonObject = try { Json.parseToJsonElement(text).jsonObject } catch (e: IllegalArgumentException) { throw Unreadable(e) }

/** The app's folder in OneDrive. Every call waits for the network, so none is for the main thread. */
interface Drive {
    /** What changed since `link` was given, and the link for the next time. Everything without one. */
    fun changes(link: String?): Pair<List<Item>, String>
    fun read(id: String): JsonObject
    /** Null if there is no such file. */
    fun readAt(path: String): Pair<Item, JsonObject>?
    /** With `eTag` it fails with 412 if the file is no longer as it was then. */
    fun write(path: String, json: JsonObject, eTag: String?): Item
    /** Keeps the bytes of a file under another name. */
    fun duplicate(path: String, to: String)
    /** What time it was there when it last answered, or null if it did not say. */
    val time: Instant?
    /** `session` keeps the address of a long upload, so that it goes on where it stopped. */
    fun upload(path: String, file: File, mime: String, session: Session, onProgress: (Float) -> Unit): Item
    fun download(id: String, to: File)
    /** How many bytes a file has there, or null if it is not there. */
    fun sizeOf(id: String): Long?
    /** With `eTag` it fails with 412 if the file is no longer as it was then. */
    fun remove(id: String, eTag: String? = null)
    /** The empty ones of the folders in the folder at this path. */
    fun emptyFolders(path: String): List<EmptyFolder>
    interface Session { var url: String? }
}

class OneDrive(private val account: Account, private val base: String = "https://graph.microsoft.com/v1.0", private val rest: (Long) -> Unit = Thread::sleep) : Drive {
    private fun <T> call(method: String, url: String, headers: Map<String, String> = emptyMap(), body: Sent? = null, open: Boolean = false, read: (Answer) -> T): T {
        var renewed = false
        var attempt = 0
        while (true) {
            // The address of an upload is a key by itself, and refuses the account's.
            val token = if (open) null else account.token()
            val key = token?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
            val wait = request(method, if (url.startsWith("http")) url else base + url, key + headers, body).use { answer ->
                answer.headers("Date")?.let { runCatching { DateTimeFormatter.RFC_1123_DATE_TIME.parse(it, Instant::from) }.getOrNull() }?.let { time = it }
                if (answer.status in 200..299) return read(answer)
                if (answer.status == 401 && token != null && !renewed) { renewed = true; account.refused(token); return@use 0 }
                val asked = answer.headers("Retry-After")?.toLongOrNull()?.coerceAtLeast(0)
                val busy = answer.status == 429 || answer.status in 502..504
                // A long wait is for the next time, as nothing else would go on meanwhile.
                if (!busy || attempt == 3 || (asked ?: 0) > 60) {
                    val said = runCatching { Json.parseToJsonElement(answer.text()).jsonObject["error"]!!.jsonObject.string("message") }.getOrNull()
                    throw DriveError(answer.status, "OneDrive ${answer.status}" + said?.let { ": $it" }.orEmpty(), if (busy) asked ?: 0 else 0)
                }
                asked ?: (1L shl attempt)
            }
            if (wait > 0) rest(wait * 1000) // busy: wait as asked
            attempt++
        }
    }
    private fun json(answer: Answer) = jsonOf(answer.text())
    private fun at(path: String) = "/me/drive/special/approot:/" + path.split('/').joinToString("/") { encoded(it) }
    private fun item(json: JsonObject) = Item(json.string("id")!!, json.string("name").orEmpty(), json.string("eTag").orEmpty(), "file" in json, "deleted" in json)

    override fun changes(link: String?): Pair<List<Item>, String> {
        val items = LinkedHashMap<String, Item>() // one that is listed twice is as it was listed last
        var url = link ?: "/me/drive/special/approot/delta"
        while (true) {
            val page = call("GET", url, read = ::json)
            for (it in page.getValue("value").jsonArray) item(it.jsonObject).let { i -> items[i.id] = i }
            url = page.string("@odata.nextLink") ?: return items.values.toList() to page.string("@odata.deltaLink")!!
        }
    }

    override fun read(id: String) = call("GET", "/me/drive/items/$id/content", read = ::json)
    override fun readAt(path: String) = try { call("GET", at(path)) { item(json(it)) }.let { it to read(it.id) } } catch (e: DriveError) { if (e.status == 404) null else throw e }
    override fun write(path: String, json: JsonObject, eTag: String?) =
        call("PUT", "${at(path)}:/content", eTag?.let { mapOf("If-Match" to it) }.orEmpty(), Sent.text("application/json", json.toString())) { item(json(it)) }

    override fun duplicate(path: String, to: String) {
        val bytes = call("GET", "${at(path)}:/content") { answer -> answer.body.use { it.readBytes() } }
        call("PUT", "${at(to)}:/content", body = Sent("application/octet-stream", bytes.size.toLong()) { it.write(bytes) }) {}
    }

    @Volatile override var time: Instant? = null
        private set

    override fun upload(path: String, file: File, mime: String, session: Drive.Session, onProgress: (Float) -> Unit): Item {
        val size = file.length()
        if (size <= SMALL) return call("PUT", "${at(path)}:/content?@microsoft.graph.conflictBehavior=replace", body = Sent(mime, size) { out -> file.inputStream().use { it.copyTo(out) } }) { item(json(it)) }
        var from = session.url?.let(::reached)
        if (from == null) {
            val ask = buildJsonObject { putJsonObject("item") { put("@microsoft.graph.conflictBehavior", "replace") } }
            session.url = call("POST", "${at(path)}:/createUploadSession", body = Sent.text("application/json", ask.toString())) { json(it).string("uploadUrl") }
            from = 0
        }
        while (true) {
            onProgress(from!!.toFloat() / size)
            val start: Long = from
            val end = minOf(start + PIECE, size)
            val piece = Sent("application/octet-stream", end - start) { out ->
                RandomAccessFile(file, "r").use { f ->
                    f.seek(start)
                    val part = ByteArray(64 * 1024)
                    var left = end - start
                    while (left > 0) { val n = f.read(part, 0, minOf(part.size.toLong(), left).toInt()); if (n < 0) throw IOException("the file became shorter"); out.write(part, 0, n); left -= n }
                }
            }
            val done = call("PUT", session.url!!, mapOf("Content-Range" to "bytes $start-${end - 1}/$size"), piece, open = true) { if (it.status == 202) null else item(json(it)) }
            if (done != null) { session.url = null; return done }
            from = end
        }
    }

    /** How far a stopped upload came, or null if it can't go on. */
    private fun reached(url: String): Long? = try {
        call("GET", url, open = true) { json(it)["nextExpectedRanges"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.substringBefore('-')?.toLongOrNull() }
    } catch (e: DriveError) { if (e.status == 404 || e.status == 410) null else throw e }

    override fun download(id: String, to: File) {
        to.parentFile!!.mkdirs()
        val part = File(to.path + ".part")
        try {
            call("GET", "/me/drive/items/$id/content") { answer -> answer.body.use { from -> part.outputStream().use { from.copyTo(it) } } }
            if (!part.renameTo(to)) throw IOException("${to.name} was not saved")
        } finally { part.delete() }
    }

    override fun sizeOf(id: String) = try { call("GET", "/me/drive/items/$id") { json(it) }.takeIf { "deleted" !in it }?.get("size")?.jsonPrimitive?.longOrNull } catch (e: DriveError) { if (e.status == 404) null else throw e }

    override fun remove(id: String, eTag: String?) { try { call("DELETE", "/me/drive/items/$id", eTag?.let { mapOf("If-Match" to it) }.orEmpty()) {} } catch (e: DriveError) { if (e.status != 404) throw e } }

    override fun emptyFolders(path: String): List<EmptyFolder> {
        val out = ArrayList<EmptyFolder>()
        var url: String? = "${at(path)}:/children?\$select=id,name,folder,lastModifiedDateTime&\$top=200"
        while (url != null) {
            val page = try { call("GET", url, read = ::json) } catch (e: DriveError) { if (e.status == 404) return out else throw e }
            for (it in page.getValue("value").jsonArray.map { it.jsonObject }) {
                if (it["folder"]?.jsonObject?.get("childCount")?.jsonPrimitive?.intOrNull != 0) continue
                out += EmptyFolder(it.string("id")!!, it.string("name").orEmpty(), Instant.parse(it.string("lastModifiedDateTime") ?: continue))
            }
            url = page.string("@odata.nextLink")
        }
        return out
    }

    private companion object {
        const val SMALL = 4L * 1024 * 1024
        const val PIECE = 10L * 320 * 1024 // OneDrive wants pieces of a multiple of 320 KiB
    }
}
