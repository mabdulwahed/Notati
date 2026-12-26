package io.github.mabdulwahed.notati.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import io.github.mabdulwahed.notati.ui.readPicture
import java.io.File

/** Copies a picked file into the app. Not for the main thread. */
fun Store.add(resolver: ContentResolver, uri: Uri): Attachment {
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
    return resolver.openInputStream(uri)!!.use { add(name, resolver.getType(uri) ?: "application/octet-stream", it) }
}

/** The small copy of a picture, which stays when the picture is only in OneDrive. Not for the main thread. */
internal fun shrinkPicture(from: File, to: File) { readPicture(from, 480)?.let { small -> to.outputStream().use { small.compress(Bitmap.CompressFormat.WEBP_LOSSY, 80, it) } } }
