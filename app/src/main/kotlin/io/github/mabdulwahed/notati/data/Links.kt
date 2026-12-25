package io.github.mabdulwahed.notati.data

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import io.github.mabdulwahed.notati.text.*
import io.github.mabdulwahed.notati.ui.readPicture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.security.MessageDigest

/** A web page that a note leads to. The same page with and without a place in it, or by http and https, has one `key`. */
data class Link(val key: String, val url: String) {
    val host = siteOf(key)
    /** A post on X: who wrote it, where the address says so, and its number. X gives a page without words to those who are not signed in. */
    val post = POST.find(key)?.let { m -> Post(m.groupValues[1].takeIf { it.isNotEmpty() && it != "i" }, m.groupValues[2]) }
}

data class Post(val user: String?, val id: String)
private val POST = Regex("""^https://(?:www\.|mobile\.)?(?:x|twitter)\.com/(?:(\w+)|i/web)/status(?:es)?/(\d+)""", RegexOption.IGNORE_CASE)

fun linkOf(url: String): Link? {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
    val rest = url.substringAfter("//").substringBefore('#')
    return Link("https://$rest", url).takeIf { '.' in it.host }
}

/** The pages a text leads to, once each and in its order. */
fun linksOf(doc: Doc): List<Link> = (doc.marks.filter { it.style == Style.LINK } + doc.addresses).sortedBy { it.start }.mapNotNull { linkOf(it.href.orEmpty()) }.distinctBy { it.key }

fun linksOf(note: Note): List<Link> {
    // Most notes have none, and reading the HTML of each takes time.
    fun has(s: String) = s.contains("http", true) || s.contains("www.", true)
    val inTitle = if (has(note.title)) linksOf(Doc(note.title.replace('\n', ' '))) else emptyList()
    val inText = if (has(note.body)) linksOf(parseHtml(note.body)) else emptyList()
    return (inTitle + inText).distinctBy { it.key }
}

/** What a page says about itself. */
data class Page(val title: String, val image: String?)

/** Titles that name the site, or its door, and not the page. */
private val NO_TITLE = setOf(
    "x", "twitter", "instagram", "facebook", "tiktok", "threads", "reddit", "linkedin", "snapchat", "log in", "login", "sign in", "sign up", "error", "loading...", "just a moment...",
    "access denied", "403 forbidden", "attention required! | cloudflare", "tiktok - make your day", "login • instagram", "instagram login", "facebook - log in or sign up", "facebook – log in or sign up",
)
fun saysNothing(title: String) = title.trim().lowercase() in NO_TITLE

/** What X says about a post: its words, without the addresses of its pictures, and who wrote it. */
fun readPost(json: String): Preview {
    val said = Json.parseToJsonElement(json).jsonObject
    fun text(key: String) = (said[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val words = Regex("<p\\b[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(text("html"))?.groupValues?.get(1).orEmpty()
    val plain = unescapeHtml(words.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]*>"), "")).replace(Regex("""(https?://t\.co/|pic\.(twitter|x)\.com/)\S+"""), " ")
    return Preview(plain.replace(Regex("\\s+"), " ").trim().take(300), null, text("author_name").trim().ifEmpty { null })
}

/** As much of a page's title as fits the title of a note. */
fun shortTitle(title: String, most: Int = 80): String {
    if (title.length <= most) return title
    val cut = title.take(most)
    return cut.substring(0, cut.lastIndexOf(' ').takeIf { it > most / 2 } ?: most).trimEnd(' ', '.', ',', '،', ':', '-') + "…"
}

private val META = Regex("""<meta\b(?:[^>"']++|"[^"]*"|'[^']*')*+>""", RegexOption.IGNORE_CASE)
private val TITLE = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val CHARSET = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)

fun readPage(bytes: ByteArray, contentType: String?, url: String): Page {
    val start = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
    val name = (CHARSET.find(contentType.orEmpty()) ?: CHARSET.find(start))?.groupValues?.get(1)
    val html = String(bytes, runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8))
    val said = HashMap<String, String>()
    for (tag in META.findAll(html)) {
        val attributes = attributesOf(tag.value.drop(5).dropLast(1))
        val key = (attributes["property"] ?: attributes["name"])?.lowercase() ?: continue
        val content = attributes["content"]?.trim().orEmpty()
        if (content.isNotEmpty()) said.putIfAbsent(key, content)
    }
    fun String.line() = replace(Regex("\\s+"), " ").trim().take(200)
    val title = said["og:title"] ?: said["twitter:title"] ?: TITLE.find(html)?.let { unescapeHtml(it.groupValues[1]) } ?: ""
    val image = (said["og:image:secure_url"] ?: said["og:image"] ?: said["twitter:image"])?.let { runCatching { URI(url).resolve(it.replace(" ", "%20")).toString() }.getOrNull() }
    return Page(title.line(), image?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://") })
}

/** `by` is who wrote it, for a post. */
data class Preview(val title: String, val picture: File?, val by: String? = null)

/** What the cards of links show. It is read from the pages themselves and kept in the phone's cache. Called on the main thread. */
class Previews(private val folder: File, private val scope: CoroutineScope, private val load: (String, Int) -> Loaded) {
    private val found = mutableStateMapOf<String, Preview>()
    private val tried = HashSet<String>() // one that fails is tried again the next time the app starts
    private val reading = Dispatchers.IO.limitedParallelism(3)

    operator fun get(link: Link): Preview? = found[link.key]

    fun want(links: List<Link>) {
        for (link in links) if (link.key !in found && tried.add(link.key)) scope.launch {
            runCatching { page(link) }.onFailure { Log.i("Previews", "no preview", it) }
        }
    }

    /** What is known about a page, read now if it was not yet. Null when the site has nothing to say; throws when it could not be asked. */
    suspend fun page(link: Link): Preview? = found[link.key] ?: withContext(reading) { runCatching { kept(link) }.getOrNull() ?: read(link) }?.also { found[link.key] = it }

    private fun fileOf(link: Link, type: String) = File(folder, MessageDigest.getInstance("SHA-256").digest(link.key.toByteArray()).joinToString("") { "%02x".format(it) } + type)

    private fun kept(link: Link): Preview? {
        val saved = fileOf(link, ".json").takeIf { it.exists() } ?: return null
        val said = Json.parseToJsonElement(saved.readText()).jsonObject
        val title = said["title"]!!.jsonPrimitive.content
        if (saysNothing(title)) return null // kept before such titles were left out
        return Preview(title, fileOf(link, ".jpg").takeIf { it.exists() }, said["by"]?.jsonPrimitive?.content)
    }

    /** An answer can be anything, like a page where JSON was asked for, and none may close the app. */
    private fun read(link: Link) = try { fetch(link) } catch (e: RuntimeException) { throw IOException("not readable: ${link.host}", e) }

    private fun fetch(link: Link): Preview? {
        if (link.post != null) {
            val said = readPost(String(load("https://publish.x.com/oembed?omit_script=1&dnt=true&url=https://x.com/${link.post.user ?: "i"}/status/${link.post.id}", 1 shl 20).bytes))
            keep(link, said)
            return said
        }
        val answer = load(link.key, 1 shl 20)
        if (answer.type?.contains("html", true) != true) return null
        val page = readPage(answer.bytes, answer.type, answer.url).let { if (saysNothing(it.title)) it.copy(title = "") else it }
        if (page.title.isEmpty() && page.image == null) return null
        folder.mkdirs()
        val picture = fileOf(link, ".jpg")
        if (page.image != null) runCatching {
            val whole = File(folder, picture.name + ".part")
            try {
                whole.writeBytes(load(page.image, 6 shl 20).bytes)
                readPicture(whole, 480)?.let { small -> picture.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
            } finally { whole.delete() }
        }.onFailure { Log.i("Previews", "no picture", it) }
        return Preview(page.title, picture.takeIf { it.exists() }).also { keep(link, it) }
    }

    private fun keep(link: Link, preview: Preview) {
        folder.mkdirs()
        fileOf(link, ".json").writeText(buildJsonObject { put("title", preview.title); preview.by?.let { put("by", it) } }.toString())
    }

    fun size() = folder.listFiles().orEmpty().sumOf { it.length() }
    fun clear() { folder.listFiles().orEmpty().forEach { it.delete() }; found.clear(); tried.clear() }
}

/** The site answered that it will not show the page, and asking again will not help. */
class Refused(message: String) : IOException(message)

class Loaded(val bytes: ByteArray, val type: String?, val url: String)

/** The start of what is at an address, up to `limit`. */
internal fun download(url: String, limit: Int): Loaded {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000; connection.readTimeout = 10_000
        // Some sites answer an unknown visitor with an empty page.
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36")
        connection.setRequestProperty("Accept-Language", "ar,en;q=0.8")
        val code = connection.responseCode
        if (code != 200) "$code from ${connection.url.host}".let { throw if (code in 400..499 && code != 429 && code != 408) Refused(it) else IOException(it) }
        return Loaded(connection.inputStream.use { it.first(limit) }, connection.contentType, connection.url.toString())
    } finally { connection.disconnect() }
}

private fun InputStream.first(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val part = ByteArray(16 * 1024)
    while (out.size() < limit) { val n = read(part, 0, minOf(part.size, limit - out.size())); if (n < 0) break; out.write(part, 0, n) }
    return out.toByteArray()
}
