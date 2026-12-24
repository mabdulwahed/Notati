package io.github.mabdulwahed.notati.draw

import android.view.InputDevice
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.ui.*

private val PEN_COLORS = listOf(0xff1c1c1e to R.string.color_black, 0xff2478e8 to R.string.color_blue, 0xffd92d2d to R.string.color_red, 0xff1f9d55 to R.string.color_green, 0xffe07800 to R.string.color_orange, 0xff7c3fd6 to R.string.color_purple, 0xff8a5a35 to R.string.color_brown)
private val MARKER_COLORS = listOf(0xffffd400 to R.string.color_yellow, 0xff5ee06a to R.string.color_green, 0xff4fc3ff to R.string.color_blue, 0xffff7eb6 to R.string.color_pink, 0xffffa033 to R.string.color_orange, 0xffb78bff to R.string.color_purple, 0xffb0b0b8 to R.string.color_gray)
private val WIDTHS = listOf(R.string.thin, R.string.medium, R.string.thick)
private fun widthOf(tool: Tool, step: Int) = (if (tool == Tool.HIGHLIGHTER) listOf(20f, 34f, 54f) else listOf(3f, 5.5f, 10f))[step]

/** Whether this phone comes with a pen. */
fun hasPen() = InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.supportsSource(InputDevice.SOURCE_STYLUS) == true }

/** A page to draw on, over the note. */
@Composable
fun DrawPage(sketch: Sketch, prefs: Prefs, onDone: () -> Unit) {
    val c = LocalColors.current
    val marker = sketch.tool == Tool.HIGHLIGHTER
    val colors = if (marker) MARKER_COLORS else PEN_COLORS
    val color = (if (marker) prefs.markerColor else prefs.penColor).coerceIn(colors.indices)
    val step = when (sketch.tool) { Tool.HIGHLIGHTER -> prefs.markerWidth; Tool.ERASER -> prefs.eraserWidth; else -> prefs.penWidth }.coerceIn(WIDTHS.indices)
    val finger = prefs.fingerDraws ?: remember { !hasPen() }
    // At once, not after the page is drawn, as a line may be begun before that.
    remember(sketch.tool, color, step, finger) { sketch.color = colors[color].first.toInt(); sketch.width = widthOf(sketch.tool, step); sketch.finger = finger; 0 }
    BackHandler(onBack = onDone)

    // Touches on the bars do not reach the note underneath.
    Column(Modifier.fillMaxSize().background(c.page).pointerInput(Unit) {}.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(R.drawable.ic_undo_2, stringResource(R.string.undo), enabled = sketch.canUndo, onClick = sketch::undo)
            GlyphButton(R.drawable.ic_redo_2, stringResource(R.string.redo), enabled = sketch.canRedo, onClick = sketch::redo)
            GlyphButton(R.drawable.ic_pointer, stringResource(R.string.finger_draws), on = finger, tint = if (finger) c.accent else c.muted) { prefs.chooseFinger(!finger) }
            Spacer(Modifier.weight(1f))
            TextButton(onDone) { Text(stringResource(R.string.done), color = c.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        }
        HorizontalDivider(color = c.line)
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            // It is read here so that the view is drawn again.
            val shown = listOf(sketch.strokes, sketch.selected)
            AndroidView({ DrawView(it, sketch, Light.accent.toArgb()) }, Modifier.fillMaxSize(), update = { shown.size; it.invalidate() })
            if (sketch.strokes.isEmpty() && !sketch.canUndo) Text(
                stringResource(if (finger) R.string.draw_hint_finger else R.string.draw_hint_pen), Modifier.align(Alignment.TopCenter).padding(32.dp), Light.muted, fontSize = 15.sp, textAlign = TextAlign.Center,
            )
        }
        HorizontalDivider(color = c.line)
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth(), Arrangement.SpaceAround, Alignment.CenterVertically) {
                for ((tool, icon, name) in listOf(
                    Triple(Tool.PEN, R.drawable.ic_pen_line, R.string.pen), Triple(Tool.HIGHLIGHTER, R.drawable.ic_highlighter, R.string.highlighter),
                    Triple(Tool.ERASER, R.drawable.ic_eraser, R.string.eraser), Triple(Tool.SELECT, R.drawable.ic_lasso_select, R.string.select_part),
                )) GlyphButton(icon, stringResource(name), on = sketch.tool == tool, tint = if (sketch.tool == tool) c.accent else c.text) { sketch.choose(tool) }
                Box(Modifier.size(1.dp, 28.dp).background(c.line))
                if (sketch.tool == Tool.SELECT) {
                    Spacer(Modifier.width(48.dp))
                    GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete), enabled = sketch.selected.isNotEmpty(), tint = c.red, onClick = sketch::deleteSelected)
                    Spacer(Modifier.width(48.dp))
                } else for ((i, name) in WIDTHS.withIndex()) {
                    val label = stringResource(name)
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if (i == step) c.soft else Color.Transparent).selectable(i == step, role = Role.RadioButton) { prefs.chooseWidth(sketch.tool, i) }.semantics { contentDescription = label },
                        Alignment.Center,
                    ) { Box(Modifier.size((6 + i * 6).dp).background(if (i == step) c.accent else c.text, CircleShape)) }
                }
            }
            Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().height(48.dp), Arrangement.SpaceAround, Alignment.CenterVertically) {
                when (sketch.tool) {
                    Tool.PEN, Tool.HIGHLIGHTER -> for ((i, it) in colors.withIndex()) {
                        val label = stringResource(it.second)
                        Box(Modifier.size(48.dp).clip(CircleShape).selectable(i == color, role = Role.RadioButton) { prefs.chooseInk(marker, i) }.semantics { contentDescription = label }, Alignment.Center) {
                            // The ring tells black from a dark page.
                            Box(Modifier.size(36.dp).border(if (i == color) 3.dp else 0.dp, if (i == color) c.accent else Color.Transparent, CircleShape).padding(5.dp).background(Color(it.first), CircleShape).border(1.dp, c.muted.copy(alpha = .5f), CircleShape))
                        }
                    }
                    Tool.ERASER -> Text(stringResource(R.string.eraser_hint), color = c.muted, fontSize = 14.sp)
                    Tool.SELECT -> Text(stringResource(if (sketch.selected.isEmpty()) R.string.select_hint else R.string.move_hint), color = c.muted, fontSize = 14.sp)
                }
            }
        }
    }
}
