package io.github.mabdulwahed.notati.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.Note
import io.github.mabdulwahed.notati.R

@Composable
fun NotesScreen(notes: List<Note>, onOpen: (Note) -> Unit, onNew: () -> Unit, onBackup: () -> Unit) {
    val c = LocalColors.current
    val (pinned, others) = notes.filter { !it.trashed }.sortedByDescending { it.updatedAt }.partition { it.pinned }
    Box(Modifier.fillMaxSize().background(c.page).systemBarsPadding()) {
        LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp)) {
            item {
                Text(stringResource(R.string.notes), Modifier.padding(vertical = 12.dp), c.text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card)) {
                    Text(stringResource(R.string.trial_note), Modifier.padding(16.dp, 14.dp), c.muted, fontSize = 15.sp, lineHeight = 22.sp)
                    HorizontalDivider(color = c.line)
                    Row(Modifier.fillMaxWidth().clickable(onClick = onBackup).heightIn(min = 56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_folder_open, null, c.accent)
                        Text(stringResource(R.string.open_backup), color = c.accent, fontSize = 17.sp)
                    }
                }
            }
            group(pinned, true, onOpen)
            group(others, false, onOpen)
        }
        FloatingActionButton(onNew, Modifier.align(Alignment.BottomEnd).padding(20.dp).size(56.dp), CircleShape, c.fill, c.onFill) {
            Glyph(R.drawable.ic_square_pen, stringResource(R.string.new_note), c.onFill)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.group(notes: List<Note>, pinned: Boolean, onOpen: (Note) -> Unit) {
    if (notes.isEmpty()) return
    item { Text(stringResource(if (pinned) R.string.pinned else R.string.notes), Modifier.padding(4.dp, 20.dp, 4.dp, 8.dp), LocalColors.current.muted, fontSize = 15.sp) }
    itemsIndexed(notes, { _, n -> n.id }) { i, note ->
        val c = LocalColors.current
        val top = if (i == 0) 16.dp else 0.dp
        val bottom = if (i == notes.lastIndex) 16.dp else 0.dp
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(c.card).clickable { onOpen(note) }) {
            Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
                val text = note.text.replace(Regex("\\s+"), " ").trim()
                val direction = LocalTextStyle.current.copy(textDirection = TextDirection.ContentOrRtl)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(note.title.ifBlank { stringResource(R.string.untitled) }, Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = direction)
                    if (note.attachments.isNotEmpty()) {
                        Text("${note.attachments.size}", Modifier.padding(start = 8.dp, end = 4.dp), c.muted, fontSize = 14.sp)
                        Glyph(R.drawable.ic_paperclip, stringResource(R.string.files), c.muted, 16.dp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dateText(LocalContext.current, note.updatedAt, true), color = c.muted, fontSize = 15.sp, maxLines = 1)
                    Text(text.take(120).ifEmpty { stringResource(R.string.no_text) }, Modifier.weight(1f), c.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (i < notes.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp), color = c.line)
        }
    }
}
