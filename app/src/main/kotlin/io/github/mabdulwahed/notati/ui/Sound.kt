package io.github.mabdulwahed.notati.ui

import android.text.format.DateUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Player
import io.github.mabdulwahed.notati.data.Recorder
import kotlinx.coroutines.delay
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private fun timeText(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000).map { if (it.isDigit()) '0' + it.digitToInt() else it }.joinToString("")

/** Over the tools of a note while it is recorded for, so that writing can go on. */
@Composable
fun RecordingBar(recorder: Recorder, onSave: () -> Unit) {
    val c = LocalColors.current
    var time by remember { mutableLongStateOf(recorder.elapsed()) }
    var loud by remember { mutableFloatStateOf(0f) }
    var cancelling by remember { mutableStateOf(false) }
    LaunchedEffect(recorder.paused) { while (true) { time = recorder.elapsed(); loud = recorder.loudness(); delay(100) } }
    val size by animateFloatAsState(if (recorder.paused) 1f else 1f + minOf(1f, loud * 3))
    Row(Modifier.fillMaxWidth().background(c.page).heightIn(min = 60.dp).padding(start = 18.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        // It grows with the sound, which shows that the microphone hears.
        Box(Modifier.size(24.dp), Alignment.Center) { Box(Modifier.size(12.dp).graphicsLayer { scaleX = size; scaleY = size }.background(if (recorder.paused) c.muted else c.red, CircleShape)) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(timeText(time), color = c.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, fontFeatureSettings = "tnum"))
            Text(stringResource(if (recorder.paused) R.string.recording_paused else R.string.recording), color = c.muted, fontSize = 13.sp)
        }
        GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.record_cancel), tint = c.red) { cancelling = true }
        GlyphButton(if (recorder.paused) R.drawable.ic_mic else R.drawable.ic_pause, stringResource(if (recorder.paused) R.string.record_resume else R.string.record_pause)) { recorder.togglePause() }
        Button(onSave, Modifier.padding(start = 6.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.save), fontSize = 16.sp) }
    }
    if (cancelling) Confirm(stringResource(R.string.record_cancel_confirm), null, stringResource(R.string.delete), { cancelling = false }) { recorder.cancel() }
}

/** A sound file in a note: its button, and while it is open how far it is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SoundRow(player: Player, att: Attachment, onToggle: () -> Unit) {
    val c = LocalColors.current
    val open = player.id == att.id
    val playing = open && player.playing
    LaunchedEffect(playing) { while (playing) { player.follow(); delay(200) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(c.fill).clickable(role = Role.Button, onClick = onToggle), Alignment.Center) {
            Glyph(if (playing) R.drawable.ic_pause else R.drawable.ic_play, stringResource(if (playing) R.string.record_pause else R.string.play), c.onFill, 22.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(att.name.substringBeforeLast('.'), color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            val length = att.json["duration"]?.jsonPrimitive?.longOrNull
            if (open) {
                val where = stringResource(R.string.play_position)
                // Dragging moves only the handle, and the sound follows when it is let go.
                var dragged by remember { mutableStateOf<Float?>(null) }
                Slider(
                    dragged ?: player.position.toFloat(), { dragged = it }, Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = where }, onValueChangeFinished = { dragged?.let { player.seek(it.toInt()) }; dragged = null },
                    valueRange = 0f..maxOf(1, player.length).toFloat(), colors = SliderDefaults.colors(thumbColor = c.fill, activeTrackColor = c.fill, inactiveTrackColor = c.line),
                )
                Row {
                    Text(timeText((dragged ?: player.position.toFloat()).toLong()), Modifier.weight(1f), c.muted, fontSize = 13.sp)
                    Text(timeText(player.length.toLong()), color = c.muted, fontSize = 13.sp)
                }
            } else Text(listOfNotNull(length?.let(::timeText), sizeText(LocalContext.current, att.size)).joinToString(" • "), color = c.muted, fontSize = 13.sp)
        }
    }
}
