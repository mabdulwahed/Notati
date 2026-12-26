package io.github.mabdulwahed.notati.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import kotlin.math.roundToInt

/** The pictures that are shown, no larger than a screen needs them, as a photo of a phone takes 50 MB when it is whole. */
class Pictures(private val most: Int, private val kept: Int) {
    private val made = object : LinkedHashMap<String, ImageBitmap?>(16, .75f, true) { override fun removeEldestEntry(eldest: Map.Entry<String, ImageBitmap?>) = size > kept }

    @Synchronized fun ready(id: String): ImageBitmap? = made[id]
    fun of(id: String, file: File?): ImageBitmap? {
        ready(id)?.let { return it }
        if (file == null || !file.exists()) return null
        return read(file, most)?.also { synchronized(this) { made[id] = it } }
    }
}

/** A small copy for the card of a link. */
fun shrinkPicture(from: File, to: File) {
    val small = read(from, 480) ?: return
    Image.makeFromBitmap(small.asSkiaBitmap()).use { image -> image.encodeToData(EncodedImageFormat.JPEG, 82)?.let { to.writeBytes(it.bytes) } }
}

/** Null for a file that is no picture. */
private fun read(file: File, most: Int): ImageBitmap? = runCatching {
    Image.makeFromEncoded(file.readBytes()).use { whole ->
        val part = minOf(1f, most.toFloat() / whole.width)
        val (width, height) = maxOf(1, (whole.width * part).roundToInt()) to maxOf(1, (whole.height * part).roundToInt())
        val small = Bitmap().apply { allocN32Pixels(width, height) }
        Canvas(small).drawImageRect(whole, Rect.makeWH(whole.width.toFloat(), whole.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()), SamplingMode.MITCHELL, null, true)
        small.setImmutable().asComposeImageBitmap()
    }
}.getOrNull()
