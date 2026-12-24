package io.github.mabdulwahed.notati.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.github.mabdulwahed.notati.editor.EditorColors

data class Colors(
    val accent: Color, val fill: Color, val onFill: Color, val soft: Color,
    val page: Color, val card: Color, val text: Color, val muted: Color, val line: Color,
    val editor: EditorColors,
)

private fun colors(accent: Long, fill: Long, onFill: Long, page: Long, card: Long, text: Long, muted: Long, line: Long, code: Long, highlight: Long) = Colors(
    Color(accent), Color(fill), Color(onFill), Color(fill).copy(alpha = .16f), Color(page), Color(card), Color(text), Color(muted), Color(line),
    EditorColors(Color(text).toArgb(), Color(muted).toArgb(), Color(accent).toArgb(), Color(fill).toArgb(), Color(onFill).toArgb(), Color(line).toArgb(), Color(code).toArgb(), Color(highlight).toArgb()),
)

val Light = colors(0xffa87400, 0xffdc9f00, 0xffffffff, 0xfff2f2f7, 0xffffffff, 0xff1c1c1e, 0xff6a6a70, 0xffe4e4e9, 0xfff2f2f7, 0xffffe9a3)
val Dark = colors(0xfff2b71f, 0xfff2b71f, 0xff2a1e00, 0xff000000, 0xff1c1c1e, 0xfff4f4f6, 0xffa3a3aa, 0xff333337, 0xff2a2a2d, 0xff6b5200)

val LocalColors = staticCompositionLocalOf { Light }

/** Yellow, light or dark as the phone is. Text is in the phone's own font. */
@Composable
fun NotatiTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c.accent, onPrimary = c.onFill, background = c.page, onBackground = c.text, surface = c.card, onSurface = c.text,
        onSurfaceVariant = c.muted, surfaceContainerHigh = c.card, surfaceContainerLow = c.page, outline = c.muted, outlineVariant = c.line,
    )
    // The trial is in Arabic only.
    CompositionLocalProvider(LocalColors provides c, LocalLayoutDirection provides LayoutDirection.Rtl) { MaterialTheme(scheme, content = content) }
}
