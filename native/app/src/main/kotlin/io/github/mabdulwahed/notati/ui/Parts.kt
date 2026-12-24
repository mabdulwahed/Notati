package io.github.mabdulwahed.notati.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.data.findRanges
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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

/** One row of a group that looks like a single card. */
fun cardShape(first: Boolean, last: Boolean): Shape {
    val (top, bottom) = (if (first) 18.dp else 0.dp) to (if (last) 18.dp else 0.dp)
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun GroupTitle(text: String, @DrawableRes icon: Int? = null) = Row(Modifier.padding(8.dp, 18.dp, 8.dp, 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (icon != null) Glyph(icon, null, LocalColors.current.accent, 16.dp)
    Text(text, Modifier.semantics { heading() }, LocalColors.current.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun IconTile(@DrawableRes icon: Int, tint: Color = LocalColors.current.accent, back: Color = LocalColors.current.soft) =
    Box(Modifier.size(32.dp).background(back, RoundedCornerShape(9.dp)), Alignment.Center) { Glyph(icon, null, tint, 20.dp) }

@Composable
fun MenuRow(@DrawableRes icon: Int, text: String, tint: Color = LocalColors.current.accent, value: String? = null, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, tint, 22.dp)
        Text(text, Modifier.weight(1f), if (tint == c.red) c.red else c.text, fontSize = 17.sp)
        if (value != null) Text(value, color = c.muted, fontSize = 15.sp)
    }
}

@Composable
fun CardColumn(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalColors.current.card), content = content)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = LocalColors.current.page) {
    // The dialog a sheet lives in does not take the direction of the page behind it.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(Modifier.fillMaxWidth().padding(18.dp, 0.dp, 18.dp, 18.dp).imePadding()) {
            if (title != null) Text(title, Modifier.padding(bottom = 14.dp).semantics { heading() }, LocalColors.current.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrRtl))
            content()
        }
    }
}

@Composable
fun Confirm(title: String, text: String?, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onConfirm() }) { Text(action, color = LocalColors.current.red, fontSize = 16.sp) } },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel), fontSize = 16.sp) } },
    title = { Text(title, fontSize = 19.sp) }, text = text?.let { { Text(it, fontSize = 16.sp) } },
)

/** The big round button of the bottom bar, with what stands beside it. */
@Composable
fun BottomPill(text: String, modifier: Modifier, onTasks: () -> Unit, onNew: () -> Unit) {
    val c = LocalColors.current
    Row(
        modifier.navigationBarsPadding().padding(18.dp, 0.dp, 18.dp, 16.dp).fillMaxWidth().height(64.dp).shadow(if (c.dark) 0.dp else 10.dp, CircleShape)
            .background(c.card, CircleShape).then(if (c.dark) Modifier.border(1.dp, c.line, CircleShape) else Modifier).padding(start = 24.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), c.muted, fontSize = 15.sp, maxLines = 1)
        GlyphButton(R.drawable.ic_square_check, stringResource(R.string.new_tasks), onClick = onTasks)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(48.dp).clip(CircleShape).background(c.fill).clickable(role = Role.Button, onClick = onNew), Alignment.Center) {
            Glyph(R.drawable.ic_square_pen, stringResource(R.string.new_note), c.onFill)
        }
    }
}

/** The words that were searched for, marked. */
@Composable
fun marked(text: String, words: List<String>): AnnotatedString {
    val c = LocalColors.current
    return remember(text, words, c) {
        buildAnnotatedString {
            append(text)
            for (r in findRanges(text, words)) addStyle(SpanStyle(background = Color(c.editor.highlight)), r.first, r.last + 1)
        }
    }
}

private val arabic: Locale = Locale.forLanguageTag("ar-u-nu-latn")

/** `short` is for lists: the time today, then yesterday, the day of the week, and the date. */
fun dateText(context: Context, iso: String, short: Boolean): String {
    val at = runCatching { Instant.parse(iso) }.getOrNull()?.atZone(ZoneId.systemDefault()) ?: return ""
    val time = at.format(DateTimeFormatter.ofPattern("h:mm a", arabic))
    val today = LocalDate.now()
    return when (at.toLocalDate()) {
        today -> if (short) time else context.getString(R.string.today, time)
        today.minusDays(1) -> if (short) context.getString(R.string.yesterday_short) else context.getString(R.string.yesterday, time)
        else -> if (short && at.toLocalDate().isAfter(today.minusDays(7)) && at.toLocalDate().isBefore(today)) at.format(DateTimeFormatter.ofPattern("EEEE", arabic))
        else at.format(DateTimeFormatter.ofPattern(if (at.year == today.year) "d MMMM" else "d MMMM yyyy", arabic)) + if (short) "" else "، $time"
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
