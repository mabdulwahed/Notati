package io.github.mabdulwahed.notati.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.R
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun Glyph(@DrawableRes icon: Int, label: String?, tint: Color, size: Dp = 24.dp) = Icon(painterResource(icon), label, Modifier.size(size), tint)

@Composable
fun GlyphButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, tint: Color = LocalColors.current.accent, onClick: () -> Unit) {
    val c = LocalColors.current
    Box(
        modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) c.soft else Color.Transparent)
            .selectable(on, enabled, Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Glyph(icon, label, if (!enabled) c.muted.copy(alpha = .4f) else if (on) c.accent else tint) }
}

private val arabic: Locale = Locale.forLanguageTag("ar-u-nu-latn")

fun dateText(context: Context, iso: String, short: Boolean): String {
    val at = runCatching { Instant.parse(iso) }.getOrNull()?.atZone(ZoneId.systemDefault()) ?: return ""
    val time = at.format(DateTimeFormatter.ofPattern("h:mm a", arabic))
    val today = LocalDate.now()
    return when (at.toLocalDate()) {
        today -> if (short) time else context.getString(R.string.today, time)
        today.minusDays(1) -> if (short) context.getString(R.string.yesterday_short) else context.getString(R.string.yesterday, time)
        else -> at.format(DateTimeFormatter.ofPattern(if (at.year == today.year) "d MMMM" else "d MMMM yyyy", arabic)) + if (short) "" else "، $time"
    }
}

fun sizeText(context: Context, bytes: Long) =
    if (bytes < 1024 * 1024) context.getString(R.string.size_kb, "${maxOf(1, bytes / 1024)}") else context.getString(R.string.size_mb, "%.1f".format(Locale.ENGLISH, bytes / 1048576.0))

/** Reads a picture no larger than the screen needs. Null for a file that is not a picture this phone can read. */
fun readPicture(file: File, width: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        if (info.size.width > width) decoder.setTargetSize(width, maxOf(1, info.size.height * width / info.size.width))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}.getOrNull()
