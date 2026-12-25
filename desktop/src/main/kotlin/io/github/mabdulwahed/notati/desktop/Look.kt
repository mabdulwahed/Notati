package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadXmlImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.text.isRtl
import org.xml.sax.InputSource

/** The colours of the Android app. */
data class Colors(
    val dark: Boolean, val accent: Color, val fill: Color, val onFill: Color, val page: Color, val card: Color, val text: Color, val muted: Color,
    val line: Color, val code: Color, val highlight: Color,
) {
    val soft = fill.copy(alpha = .16f)
    val selection = fill.copy(alpha = .33f)
}
val Light = Colors(false, Color(0xff885d00), Color(0xffdc9f00), Color(0xff2a1e00), Color(0xfff2f2f7), Color(0xffffffff), Color(0xff1c1c1e), Color(0xff6a6a70), Color(0xffe4e4e9), Color(0x0f000000), Color(0xffffe9a3))
val Dark = Colors(true, Color(0xfff2b71f), Color(0xfff2b71f), Color(0xff2a1e00), Color(0xff000000), Color(0xff1c1c1e), Color(0xfff4f4f6), Color(0xffa3a3aa), Color(0xff333337), Color(0x18ffffff), Color(0xff6b5200))
val LocalColors = staticCompositionLocalOf { Light }

// ---- Letters ----

private fun resource(path: String) = Colors::class.java.getResourceAsStream("/$path")!!.use { it.readBytes() }

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val Inter by lazy { resource("font/inter.ttf").let { data -> FontFamily(listOf(400, 500, 600, 700).map { Font("inter$it", data, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) }) } }
private val Plex by lazy {
    FontFamily(listOf(400 to "regular", 500 to "medium", 600 to "semibold", 700 to "bold").map { (weight, name) -> Font("plex$name", resource("font/plex_arabic_$name.ttf"), FontWeight(weight)) })
}

/** The parts of a text that go in the Arabic font. What stands between two Arabic words goes with them. */
fun arabicParts(text: String): List<IntRange> {
    val out = mutableListOf<IntRange>()
    var from = -1
    var last = -1
    for (i in text.indices) {
        val c = text[i]
        val arabic = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.ARABIC || isRtl(c) == true || c in "،؛؟"
        if (arabic) { if (from < 0) from = i; last = i }
        else if (from >= 0 && (c.isLetterOrDigit() || c.isSurrogate())) { out += from..last; from = -1 }
    }
    if (from >= 0) out += from..last
    return out
}

/** Latin letters in Inter and Arabic ones in IBM Plex Sans Arabic. */
fun paired(text: String) = AnnotatedString(text, arabicParts(text).map { AnnotatedString.Range(SpanStyle(fontFamily = Plex), it.first, it.last + 1) })
val latinFont: FontFamily get() = Inter
val arabicFont: FontFamily get() = Plex

@Composable
fun Words(text: String, modifier: Modifier = Modifier, color: Color = LocalColors.current.text, size: Int = 15, weight: FontWeight = FontWeight.Normal) =
    BasicText(remember(text) { paired(text) }, modifier, TextStyle(color, size.sp, weight, fontFamily = Inter, textDirection = TextDirection.ContentOrRtl), maxLines = 1, overflow = TextOverflow.Ellipsis)

// ---- Icons and buttons ----

private val icons = HashMap<String, ImageVector>()
/** An icon of the Android app, by its name without "ic_". */
fun icon(name: String) = icons.getOrPut(name) { resource("drawable/ic_$name.xml").inputStream().use { loadXmlImageVector(InputSource(it), Density(1f)) } }

@Composable
fun Glyph(name: String, tint: Color = LocalColors.current.text, size: Dp = 20.dp) =
    Image(rememberVectorPainter(icon(name)), null, Modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** A press that leaves the cursor in the text: a button of the toolbar must not take the keys away from the note. */
fun Modifier.press(name: String, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed(name, enabled, onClick)
@Suppress("ModifierFactoryUnreferencedReceiver")
private fun Modifier.composed(name: String, enabled: Boolean, onClick: () -> Unit) = this
    .semantics { role = Role.Button; contentDescription = name; onClick(name) { if (enabled) onClick(); enabled } }
    .pointerInput(enabled, onClick) { if (enabled) detectTapGestures { onClick() } }

@Composable
fun Tool(icon: String, name: String, on: Boolean = false, enabled: Boolean = true, tint: Color? = null, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    val mouse = remember { MutableInteractionSource() }
    val over by mouse.collectIsHoveredAsState()
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    TooltipArea({ Tip(name) }, delayMillis = 500) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).background(if (on) c.soft else if (over && enabled) c.code else Color.Transparent).hoverable(mouse).press(name, enabled, remember { { now() } }),
            Alignment.Center,
        ) { Glyph(icon, (if (on) c.accent else tint ?: c.text).let { if (enabled) it else c.muted.copy(alpha = .4f) }) }
    }
}

@Composable
private fun Tip(name: String) {
    val c = LocalColors.current
    Box(Modifier.shadow(4.dp, RoundedCornerShape(8.dp)).background(if (c.dark) Color(0xff3a3a3e) else Color(0xff2c2c2e)).padding(10.dp, 6.dp)) { Words(name, color = Color.White, size = 13) }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalColors.current
    Column(modifier.padding(8.dp).shadow(10.dp, RoundedCornerShape(12.dp)).background(if (c.dark) Color(0xff2a2a2d) else c.card).border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(6.dp), content = content)
}

@Composable
fun MenuRow(icon: String?, name: String, keys: String = "", on: Boolean = false, enabled: Boolean = true, weight: FontWeight = FontWeight.Normal, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    val mouse = remember { MutableInteractionSource() }
    val over by mouse.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(8.dp)).background(if (on) c.soft else if (over && enabled) c.code else Color.Transparent).hoverable(mouse)
            .press(name, enabled, remember { { now() } }).padding(horizontal = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val color = if (enabled) c.text else c.muted.copy(alpha = .5f)
        if (icon != null) Glyph(icon, if (enabled) c.accent else color, 18.dp)
        Words(name, Modifier.weight(1f), color, weight = weight)
        if (keys.isNotEmpty()) BasicText(keys, style = TextStyle(c.muted, 12.sp, fontFamily = Inter, textDirection = TextDirection.Ltr))
    }
}
