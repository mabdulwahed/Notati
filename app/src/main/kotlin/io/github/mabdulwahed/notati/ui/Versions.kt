package io.github.mabdulwahed.notati.ui

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Version
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.editor.isRtl
import io.github.mabdulwahed.notati.text.NOTE_LINK
import io.github.mabdulwahed.notati.text.nameLinks
import io.github.mabdulwahed.notati.text.parseHtml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What was written in a note before. One can be read whole, and brought back. */
@Composable
fun VersionsSheet(app: AppState, note: Note, pictureOf: (String) -> Bitmap?, onClose: () -> Unit, onRestore: (Version) -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    var chosen by remember { mutableStateOf<Version?>(null) }
    val versions by produceState<List<Version>?>(null, note.id) { value = app.store.versions(note.id).await().filter { it.title != note.title || it.body != note.body } }
    val version = chosen
    // Pictures that are not in the note any more
    val kept = remember(version) { version?.let(app.store::keptIn).orEmpty() }
    var keptPictures by remember(kept) { mutableStateOf<Map<String, Bitmap>?>(if (kept.isEmpty()) emptyMap() else null) }
    LaunchedEffect(kept) { if (kept.isNotEmpty()) keptPictures = withContext(Dispatchers.IO) { kept.mapNotNull { a -> readPicture(app.store.fileOf(a), context.resources.displayMetrics.widthPixels)?.let { a.id to it } }.toMap() } }
    Sheet(version?.let { dateText(context, it.at, false) } ?: stringResource(R.string.versions), onClose) {
        val list = versions
        if (version != null) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                CardColumn {
                    Column(Modifier.padding(16.dp)) {
                        if (version.title.isNotBlank()) Text(version.title, Modifier.fillMaxWidth().padding(bottom = 8.dp), c.text, fontSize = sizeOf(version.title, 21), fontWeight = FontWeight.Bold, style = fromSide())
                        val before = keptPictures
                        if (before != null) AndroidView({ ctx ->
                            NoteEditText(ctx, c.editor, app.prefs.text).apply {
                                plain = true
                                startRtl = version.title.firstNotNullOfOrNull(::isRtl) ?: resources.getBoolean(R.bool.rtl)
                                this.pictureOf = { before[it] ?: pictureOf(it) }
                                load(parseHtml(version.body) { id -> (note.attachments + kept).any { it.id == id && it.isPicture } }.nameLinks { context.nameOfLinked(app.store, it, app.hidden) })
                                readOnly = true
                            }
                        }, Modifier.fillMaxWidth())
                    }
                }
            }
            Button({ onRestore(version) }, Modifier.padding(top = 14.dp).fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.version_restore), fontSize = 17.sp) }
            TextButton({ chosen = null }, Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.version_others), color = c.accent, fontSize = 16.sp) }
        } else if (list != null && list.isEmpty()) Text(stringResource(R.string.versions_none), Modifier.padding(8.dp, 4.dp, 8.dp, 24.dp), c.muted, fontSize = 16.sp, lineHeight = 24.sp)
        else if (list != null) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                CardColumn {
                    for (v in list) {
                        if (v !== list.first()) HorizontalDivider(Modifier.padding(start = 16.dp), color = c.line)
                        Row(Modifier.fillMaxWidth().clickable { chosen = v }.heightIn(min = 60.dp).padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                                Text(dateText(context, v.at, false), color = c.text, fontSize = 17.sp)
                                val text = (if (NOTE_LINK in v.body) parseHtml(v.body).nameLinks { context.nameOfLinked(app.store, it, app.hidden) }.text else v.text).replace('\n', ' ').trim().take(200).ifEmpty { v.title }
                                Text(text, Modifier.fillMaxWidth(), c.muted, fontSize = sizeOf(text, 15), maxLines = 2, overflow = TextOverflow.Ellipsis, style = fromSide())
                            }
                            Glyph(onwards(), null, c.muted.copy(alpha = .7f), 18.dp)
                        }
                    }
                }
            }
            Text(stringResource(R.string.versions_what), Modifier.padding(8.dp, 12.dp, 8.dp, 0.dp), c.muted, fontSize = 14.sp, lineHeight = 21.sp)
        }
    }
}
