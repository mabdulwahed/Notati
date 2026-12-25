package io.github.mabdulwahed.notati.ui

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun Glyph(@DrawableRes icon: Int, label: String?, tint: Color, size: Dp = 24.dp) = Icon(painterResource(icon), label, Modifier.size(size), tint)

@Composable
fun GlyphButton(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, tint: Color = LocalColors.current.accent, glyph: Dp = 24.dp, onClick: () -> Unit) {
    val c = LocalColors.current
    Box(
        modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if (on) c.soft else Color.Transparent)
            .selectable(on, enabled, Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Glyph(icon, label, if (!enabled) c.muted.copy(alpha = .4f) else if (on) c.accent else tint, glyph) }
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

/** `leads` marks a row that opens a page. */
@Composable
fun MenuRow(@DrawableRes icon: Int, text: String, tint: Color = LocalColors.current.accent, value: String? = null, leads: Boolean = false, onClick: () -> Unit) {
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, tint, 22.dp)
        Text(text, Modifier.weight(1f), if (tint == c.red) c.red else c.text, fontSize = 17.sp)
        if (value != null) Text(value, color = c.muted, fontSize = 15.sp)
        if (leads) Glyph(onwards(), null, c.muted.copy(alpha = .7f), 18.dp)
    }
}

@Composable
fun CardColumn(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(LocalColors.current.card), content = content)

/** Material's sheet goes away in some 75 ms, which looks like a jump. This one goes as calmly as it comes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object SheetMotion : MotionScheme by MotionScheme.standard() {
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, 700f)
}

/** A sheet is a window of its own, and Android drops a keyboard that is still on its way out when one opens. So the keyboard leaves first. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Sheet(title: String?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val view = LocalView.current
    var ready by remember { mutableStateOf(keyboard.getBottom(density) == 0) }
    if (ready) MaterialTheme(motionScheme = SheetMotion) { OpenSheet(title, onClose, content) }
    else LaunchedEffect(Unit) {
        view.windowInsetsController?.hide(android.view.WindowInsets.Type.ime())
        withTimeoutOrNull(500) { snapshotFlow { keyboard.getBottom(density) }.first { it == 0 } }
        ready = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenSheet(title: String?, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = LocalColors.current.page) {
    AsOnPage {
        Column(Modifier.fillMaxWidth().padding(18.dp, 0.dp, 18.dp, 18.dp).imePadding()) {
            if (title != null) Text(title, Modifier.padding(bottom = 14.dp).semantics { heading() }, LocalColors.current.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(textDirection = byContent()))
            content()
        }
    }
}

@Composable
fun Confirm(title: String, text: String?, action: String, onClose: () -> Unit, onConfirm: () -> Unit) = Confirm(title, text, action, onClose, onClose, onConfirm)

/** `onCancel` is what happens when it is not wanted. */
@Composable
fun Confirm(title: String, text: String?, action: String, onClose: () -> Unit, onCancel: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onCancel, { TextButton({ onClose(); onConfirm() }) { AsOnPage { Text(action, color = LocalColors.current.red, fontSize = 16.sp) } } },
    dismissButton = { TextButton(onCancel) { AsOnPage { Text(stringResource(R.string.cancel), fontSize = 16.sp) } } },
    title = { AsOnPage { Text(title, fontSize = 19.sp) } }, text = text?.let { { AsOnPage { Text(it, fontSize = 16.sp) } } },
)

/** Shows whether a row that is pressed as a whole is on. */
@Composable
fun AppSwitch(on: Boolean) {
    val c = LocalColors.current
    Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = c.fill, checkedThumbColor = c.onFill, uncheckedTrackColor = c.field, uncheckedThumbColor = c.muted, uncheckedBorderColor = c.muted))
}

/** The floating button for a new note. */
@Composable
fun NewNoteButton(modifier: Modifier, onClick: () -> Unit) {
    val c = LocalColors.current
    Box(
        modifier.navigationBarsPadding().padding(20.dp).size(60.dp).shadow(if (c.dark) 0.dp else 8.dp, CircleShape).background(c.fill, CircleShape).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        Alignment.Center,
    ) { Glyph(R.drawable.ic_square_pen, stringResource(R.string.new_note), c.onFill, 26.dp) }
}

/** What was just done, with a button that undoes it. */
@Composable
fun Said(data: SnackbarData, icon: Int?) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.widthIn(max = 440.dp).heightIn(min = 56.dp).shadow(8.dp, shape).background(c.card, shape).background(c.muted.copy(alpha = .2f), shape).padding(start = 18.dp, end = if (data.visuals.actionLabel == null) 18.dp else 4.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, null, c.muted, 20.dp)
        Text(data.visuals.message, Modifier.weight(1f, fill = false).padding(vertical = 8.dp), c.text, fontSize = 16.sp)
        data.visuals.actionLabel?.let { undo ->
            Row(Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (c.dark) c.accent.copy(alpha = .15f) else c.card).clickable(role = Role.Button) { data.performAction() }.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_undo_2, null, c.accent, 18.dp)
                Text(undo, color = c.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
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

/** The arrow of a row or button that leads on to another page. */
@Composable
fun onwards() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) R.drawable.ic_chevron_left else R.drawable.ic_chevron_right
@Composable
fun backwards() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left

/** `short` is for lists: the time today, then yesterday, the day of the week, and the date. */
/** "25 December". */
fun dayText(context: Context, day: LocalDate): String = day.format(DateTimeFormatter.ofPattern("d MMMM", if (context.resources.getBoolean(R.bool.rtl)) arabic else Locale.ENGLISH))

fun dateText(context: Context, iso: String, short: Boolean): String {
    val at = runCatching { Instant.parse(iso) }.getOrNull()?.atZone(ZoneId.systemDefault()) ?: return ""
    val locale = if (context.resources.getBoolean(R.bool.rtl)) arabic else Locale.ENGLISH
    val time = at.format(DateTimeFormatter.ofPattern("h:mm a", locale))
    val today = LocalDate.now()
    return when (at.toLocalDate()) {
        today -> if (short) time else context.getString(R.string.today, time)
        today.minusDays(1) -> if (short) context.getString(R.string.yesterday_short) else context.getString(R.string.yesterday, time)
        else -> if (short && at.toLocalDate().isAfter(today.minusDays(7)) && at.toLocalDate().isBefore(today)) at.format(DateTimeFormatter.ofPattern("EEEE", locale))
        else at.format(DateTimeFormatter.ofPattern(if (at.year == today.year) "d MMMM" else "d MMMM yyyy", locale)).let { if (short) it else context.getString(R.string.date_time, it, time) }
    }
}

fun sizeText(context: Context, bytes: Long) =
    if (bytes < 1024 * 1024) context.getString(R.string.size_kb, "${maxOf(1, bytes / 1024)}") else context.getString(R.string.size_mb, "%.1f".format(Locale.ENGLISH, bytes / 1048576.0))

/** Reads a picture no larger than the screen needs. Null for a file that is not a picture this phone can read. */
fun readPicture(file: File, width: Int): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        if (info.size.width > width) decoder.setTargetSize(width, maxOf(1, info.size.height * width / info.size.width))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
}.getOrNull()
