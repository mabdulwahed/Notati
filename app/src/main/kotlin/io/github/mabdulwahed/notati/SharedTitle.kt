package io.github.mabdulwahed.notati

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.mabdulwahed.notati.data.Link
import io.github.mabdulwahed.notati.data.Preview
import io.github.mabdulwahed.notati.data.shortTitle
import io.github.mabdulwahed.notati.ui.dayText
import java.time.LocalDate

private val WORDS = Regex("""\p{L}+""")
private val CODE = Regex("""[0-9a-f]{8}-[0-9a-f-]{20,}|[0-9a-f]{16,}""", RegexOption.IGNORE_CASE)
/** What cameras and chat apps name their files with. */
private val NO_NAME = setOf(
    "img", "image", "images", "vid", "video", "ptt", "aud", "audio", "doc", "document", "stk", "pxl", "mvimg", "dsc", "photo", "screenshot",
    "file", "wa", "whatsapp", "telegram", "at", "am", "pm", "صورة", "فيديو", "ملف", "مستند", "ص", "م",
)

/** What a file's name says about it, or null when it was named by a camera or an app. */
fun nameOfFile(name: String, mime: String?): String? {
    val own = name.replace(Regex("""\.[A-Za-z0-9]{1,5}$"""), "").replace(Regex("\\s+"), " ").trim()
    val words = WORDS.findAll(CODE.replace(own, " ")).map { it.value.lowercase() }.toList()
    val media = mime != null && (mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/"))
    // A document whose name is only a number may well be known by it.
    val named = words.any { it !in NO_NAME } || (words.isEmpty() && !media && !CODE.containsMatchIn(own))
    return own.takeIf { named && it.isNotEmpty() }
}

/** "The file · WhatsApp", or "WhatsApp · 25 December" for files that have no names of their own. */
fun titleOfFiles(names: List<String?>, source: String?, date: String): String {
    val name = names.singleOrNull()
    return when {
        name != null -> listOfNotNull(name, source).joinToString(" · ")
        source != null -> "$source · $date"
        else -> ""
    }
}

/** What a post is called when its words are not known: "A post by @name on X". Null for other links. */
fun Context.nameOfPost(link: Link, page: Preview?): String? = link.post?.let { post ->
    val by = page?.by ?: post.user?.let { "\u200e@$it\u200e" }
    if (by == null) getString(R.string.a_post) else getString(R.string.post_by, by)
}

/** The title for the note of a link. A site that says nothing leaves its own name and the day. */
fun Context.titleOf(link: Link, page: Preview?): String =
    page?.title?.takeIf { it.isNotEmpty() }?.let(::shortTitle) ?: nameOfPost(link, page) ?: "${link.host} · ${dayText(this, LocalDate.now())}"

private val FROM = Regex("""^(photo|image|picture|video|audio|voice message|file|document|صورة|فيديو|ملف)s? (?:from|من) (.+)$""", RegexOption.IGNORE_CASE)

/** The titles that apps give what is shared from a chat, such as "Photo from Sara", in the app's language and with the day. */
fun Context.titleFrom(title: String, date: String): String {
    val (what, who) = FROM.find(title.trim())?.destructured ?: return title
    val kind = when (what.lowercase()) { "photo", "image", "picture", "صورة" -> R.string.photo_from; "video", "فيديو" -> R.string.video_from; "audio", "voice message" -> R.string.audio_from; else -> R.string.file_from }
    return getString(kind, who) + " · " + date
}

/**
 * The title for the note of what another app shares, when it has files and the app gave no title but perhaps the file's name.
 * Android does not say who sent a file in a chat, only which app it comes from. Not for the main thread.
 */
fun Context.titleFor(shared: Shared, referrer: Uri?): String {
    if (shared.files.isEmpty()) return shared.title
    val names = shared.files.map { uri ->
        runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
    }
    if (shared.title.isNotEmpty() && names.none { it.replace(Regex("\\s+"), " ").trim() == shared.title }) return titleFrom(shared.title, dayText(this, LocalDate.now()))
    val own = shared.files.zip(names) { uri, name -> nameOfFile(name, runCatching { contentResolver.getType(uri) }.getOrNull()) }
    return titleOfFiles(own, sourceOf(shared.files.first(), referrer), dayText(this, LocalDate.now()))
}

/** The name of the app that a file comes from: the one that hands it out, or else the one that was left for Notati. */
private fun Context.sourceOf(file: Uri, referrer: Uri?): String? {
    val giver = runCatching { packageManager.resolveContentProvider(file.authority!!, 0)?.packageName }.getOrNull()
    val left = referrer?.takeIf { it.scheme == "android-app" }?.host
    // The phone's own parts, such as its share window and its store of pictures, are not where a file comes from.
    fun known(name: String) = name != packageName && name != "android" && !name.startsWith("com.android.") && ".providers." !in name && "intentresolver" !in name
    return listOfNotNull(giver, left).filter(::known).firstNotNullOfOrNull { name ->
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(name, 0)).toString().trim() }.getOrNull()?.ifEmpty { null }
    }
}
