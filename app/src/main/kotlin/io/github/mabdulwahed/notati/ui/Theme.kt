package io.github.mabdulwahed.notati.ui

import androidx.compose.ui.res.booleanResource
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.editor.EditorColors
import io.github.mabdulwahed.notati.text.isRtl

data class Colors(
    val dark: Boolean,
    val accent: Color, val fill: Color, val onFill: Color, val soft: Color,
    val page: Color, val card: Color, val text: Color, val muted: Color, val line: Color, val field: Color,
    val red: Color, val redSoft: Color,
    /** A note's card in a list, and the line around it that tells it apart from the next. */
    val noteCard: Color, val noteEdge: Color,
    val editor: EditorColors,
) {
    /** A note's card, or its whole page when it is open. */
    fun note(color: String, page: Boolean = false): Color {
        // A tint stands on the darker of the two, or its grey text would be harder to read.
        val tint = NOTE_COLORS[color]?.first ?: return if (page) card else noteCard
        return lerp(card, tint, if (page) { if (dark) .18f else .13f } else if (dark) .26f else .20f)
    }
}

private fun colors(dark: Boolean, accent: Long, fill: Long, onFill: Long, page: Long, card: Long, text: Long, muted: Long, line: Long, field: Long, red: Long, redSoft: Long, noteCard: Long, noteEdge: Long, code: Long, highlight: Long) = Colors(
    dark, Color(accent), Color(fill), Color(onFill), Color(fill).copy(alpha = .16f), Color(page), Color(card), Color(text), Color(muted), Color(line), Color(field), Color(red), Color(redSoft), Color(noteCard), Color(noteEdge),
    EditorColors(Color(text).toArgb(), Color(muted).toArgb(), Color(accent).toArgb(), Color(fill).toArgb(), Color(onFill).toArgb(), Color(line).toArgb(), Color(code).toArgb(), Color(highlight).toArgb()),
)

val Light = colors(false, 0xff885d00, 0xffdc9f00, 0xff2a1e00, 0xfff2f2f7, 0xffffffff, 0xff1c1c1e, 0xff6a6a70, 0xffe4e4e9, 0xffe5e5ea, 0xffc9302c, 0xfffbe6e5, 0xffffffff, 0xffc9c9d1, 0x0f000000, 0xffffe9a3)
val Dark = colors(true, 0xfff2b71f, 0xfff2b71f, 0xff2a1e00, 0xff000000, 0xff1c1c1e, 0xfff4f4f6, 0xffa3a3aa, 0xff333337, 0xff1f1f22, 0xffff6b63, 0xff3d1f1e, 0xff29292c, 0xff55555b, 0x18ffffff, 0xff6b5200)

/** The colours and their names are those of the web version. */
val NOTE_COLORS = mapOf(
    "red" to (Color(0xffe23b3b) to R.string.color_red), "yellow" to (Color(0xfff5b800) to R.string.color_yellow), "green" to (Color(0xff1f9d55) to R.string.color_green),
    "blue" to (Color(0xff2478e8) to R.string.color_blue), "purple" to (Color(0xff7c3fd6) to R.string.color_purple), "pink" to (Color(0xfff27fb2) to R.string.color_pink),
    "sand" to (Color(0xff8a5a35) to R.string.color_sand),
)
val LABEL_COLORS = mapOf(
    "gray" to (Color(0xff7d8582) to R.string.color_gray), "red" to (Color(0xffe5484d) to R.string.color_red), "orange" to (Color(0xffd9660f) to R.string.color_orange),
    "yellow" to (Color(0xffa67c00) to R.string.color_yellow), "green" to (Color(0xff30a46c) to R.string.color_green), "teal" to (Color(0xff0f8f88) to R.string.color_teal),
    "blue" to (Color(0xff3e7bfa) to R.string.color_blue), "purple" to (Color(0xff8e4ec6) to R.string.color_purple), "pink" to (Color(0xffd6409f) to R.string.color_pink),
    "brown" to (Color(0xffa0714f) to R.string.color_brown),
)
fun labelColor(name: String) = (LABEL_COLORS[name] ?: LABEL_COLORS.getValue("gray")).first
/** Darker or lighter than the label's colour, to be read as text on a tint of it. */
fun Colors.labelText(name: String) = lerp(labelColor(name), if (dark) Color.White else Color.Black, if (dark) .45f else .35f)

val LocalColors = staticCompositionLocalOf { Light }

val LocalTextLook = staticCompositionLocalOf { TextLook() }
private val LocalTextDensity = staticCompositionLocalOf<Density?> { null }

/** Windows of their own, as sheets and dialogs are, start with the phone's direction and text size. This brings those of the page. */
@Composable
fun AsOnPage(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides pageDirection(), LocalDensity provides (LocalTextDensity.current ?: LocalDensity.current), content = content)

/** The app's own language says it, not the phone's. */
@Composable
fun pageDirection() = if (booleanResource(R.bool.rtl)) LayoutDirection.Rtl else LayoutDirection.Ltr

/** The direction of a text by its first letter, and that of the page for one without letters. */
@Composable
fun byContent() = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr

/**
 * For names in a list, which all start from the same side of the page in either language. Android does not count
 * the space between letters when it shortens a line, and then cuts the first letter of one that is not on its own side.
 */
@Composable
fun fromSide() = LocalTextStyle.current.copy(letterSpacing = 0.sp, textDirection = byContent(), textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left)

/** The size of a text that is written by the user, by its language. The page has the size of its own. */
@Composable
fun sizeOf(text: CharSequence, size: Int): TextUnit {
    val look = LocalTextLook.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return (size.toFloat() * look.size(text.firstNotNullOfOrNull { isRtl(it) } ?: rtl) / look.size(rtl)).sp
}

/** Yellow, light or dark. */
@Composable
fun NotatiTheme(dark: Boolean, look: TextLook = TextLook(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onFill, background = c.page, onBackground = c.text, surface = c.card, onSurface = c.text,
        onSurfaceVariant = c.muted, surfaceContainerHigh = c.card, surfaceContainerLow = c.page, surfaceContainer = c.card, outline = c.muted, outlineVariant = c.line,
        error = c.red, inverseSurface = if (dark) Color(0xff3a3a3e) else Color(0xff2c2c2e), inverseOnSurface = Color.White, inversePrimary = Color(0xfff2b71f),
    )
    val touch = LocalViewConfiguration.current
    val phone = LocalDensity.current
    val size = look.size(booleanResource(R.bool.rtl))
    val density = remember(phone, size) { Density(phone.density, phone.fontScale * size / 100) }
    val type = remember(look.paired) { Typography().let { if (look.paired) it.within(PairedFonts) else it } }
    CompositionLocalProvider(
        LocalColors provides c,
        LocalTextLook provides look,
        LocalDensity provides density,
        LocalTextDensity provides density,
        LocalLayoutDirection provides pageDirection(),
        LocalViewConfiguration provides object : ViewConfiguration by touch { override val longPressTimeoutMillis get() = 750L }, // Android's own is too quick
    ) { MaterialTheme(scheme, typography = type, content = content) }
}
