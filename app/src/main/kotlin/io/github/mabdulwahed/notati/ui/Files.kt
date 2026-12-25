package io.github.mabdulwahed.notati.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.data.contentsOf
import io.github.mabdulwahed.notati.text.parseHtml
import io.github.mabdulwahed.notati.text.withoutPicture
import io.github.mabdulwahed.notati.text.write
import java.io.File

// ---- What other apps do with a note's files ----

fun Context.uriFor(file: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", file)
fun Context.toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
fun Context.start(intent: Intent) = try { startActivity(intent) } catch (e: ActivityNotFoundException) { toast(R.string.no_app) }

/** The files that a tap waits for. Another tap meanwhile opens nothing twice. */
private val wanted = HashSet<String>()

/** Does `work` with the file, which may have to come from OneDrive first. */
fun Context.withFile(store: Store, att: Attachment, work: (File) -> Unit) {
    val file = store.fileOf(att)
    if (file.exists()) { store.used(att); return work(file) }
    val sync = (applicationContext as App).sync
    if (!sync.has(att)) return toast(R.string.file_missing)
    if (!wanted.add(att.id)) return
    toast(R.string.file_coming)
    sync.bring(att) { here -> wanted -= att.id; if (!here) toast(R.string.file_not_brought) else if ((this as? Activity)?.isDestroyed != true) work(file) }
}

fun Context.shareFile(store: Store, att: Attachment) = withFile(store, att) { file ->
    val uri = uriFor(file)
    val send = Intent(Intent.ACTION_SEND).setType(att.mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(att.name, uri)
    start(Intent.createChooser(send, null))
}

fun Context.openFile(store: Store, att: Attachment) = withFile(store, att) {
    start(Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(it), att.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** What a picture or file that was held down offers. */
@Composable
fun FileMenu(app: AppState, att: Attachment, onClose: () -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val c = LocalColors.current
    var removing by remember(att) { mutableStateOf(false) }
    if (removing) return Confirm(stringResource(if (att.isPicture) R.string.remove_picture_confirm else R.string.remove_file_confirm), null, stringResource(R.string.delete), onClose, onRemove)
    Sheet(att.name, onClose) {
        CardColumn {
            MenuRow(R.drawable.ic_folder_open, stringResource(R.string.open)) { onClose(); context.openFile(app.store, att) }
            HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
            MenuRow(R.drawable.ic_share, stringResource(R.string.share)) { onClose(); context.shareFile(app.store, att) }
            HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
            MenuRow(R.drawable.ic_trash_2, stringResource(R.string.remove_attachment), c.red) { removing = true }
        }
    }
}

@Composable
fun FileIcon(att: Attachment, modifier: Modifier = Modifier) = Box(modifier.size(40.dp).background(LocalColors.current.soft, RoundedCornerShape(10.dp)), Alignment.Center) {
    val icon = when {
        att.isPicture -> R.drawable.ic_image
        att.type == "video" -> R.drawable.ic_film
        att.isSound -> R.drawable.ic_music
        att.mime == "application/pdf" -> R.drawable.ic_file_text
        else -> R.drawable.ic_file
    }
    Glyph(icon, null, LocalColors.current.accent)
}

// ---- All of them on one page ----

private class Placed(val note: Note, val att: Attachment) { val key = "${note.id}/${att.id}" }

/** The files of all notes, those of the last edited note first. */
@Composable
fun FilesScreen(app: AppState) {
    val c = LocalColors.current
    val haptic = LocalHapticFeedback.current
    val all = remember(app.store.notes, app.hidden) { app.notes.sortedByDescending { it.updatedAt }.flatMap { n -> n.attachments.map { Placed(n, it) } } }
    var held by remember { mutableStateOf<Placed?>(null) }
    Column(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackButton(stringResource(R.string.settings)) { app.back(Screen.Files) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 48.dp)) {
            item(key = "title") { Text(stringResource(R.string.attachment), Modifier.padding(top = 4.dp, bottom = 12.dp).semantics { heading() }, c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
            itemsIndexed(all, { _, it -> it.key }) { i, it ->
                Column(
                    Modifier.animateItem().fillMaxWidth().clip(cardShape(i == 0, i == all.lastIndex)).background(c.card)
                        .combinedClickable(onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); held = it }) { app.open(Screen.Editor(it.note.id)) },
                ) {
                    FileRow(app, it)
                    if (i < all.lastIndex) HorizontalDivider(Modifier.padding(start = 80.dp), color = c.line)
                }
            }
            if (all.isEmpty()) item(key = "empty") { Text(stringResource(R.string.no_files), Modifier.fillMaxWidth().padding(vertical = 48.dp), c.muted, fontSize = 16.sp, textAlign = TextAlign.Center) }
        }
    }
    held?.let { FileMenu(app, it.att, { held = null }) { app.removeFile(it.note.id, it.att) } }
}

@Composable
private fun FileRow(app: AppState, file: Placed) {
    val c = LocalColors.current
    val (note, att) = file.note to file.att
    val title = contentsOf(app.shown(note)).title.ifEmpty { stringResource(R.string.untitled) }
    val bySide = fromSide()
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(14.dp, 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)), Alignment.Center) {
            if (att.isPicture) Thumbnail(app, listOf(att), Modifier.fillMaxSize()) else FileIcon(att, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(att.name, Modifier.fillMaxWidth(), c.text, fontSize = sizeOf(att.name, 16), maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = bySide)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Glyph(if (note.trashed) R.drawable.ic_trash_2 else R.drawable.ic_notebook_text, if (note.trashed) stringResource(R.string.trash) else null, c.muted, 14.dp)
                Text(title, Modifier.weight(1f), c.muted, fontSize = sizeOf(title, 14), maxLines = 1, overflow = TextOverflow.Ellipsis, style = bySide)
            }
        }
        Text(sizeText(LocalContext.current, att.size), color = c.muted, fontSize = 14.sp)
    }
}

/** Takes a file out of a note that is not open, and deletes it unless another note has it too. */
fun AppState.removeFile(noteId: String, att: Attachment) {
    val note = store.note(noteId) ?: return
    val doc = parseHtml(note.body)
    val left = note.copy(attachments = note.attachments.filter { it.id != att.id })
    // The text is written again only where it changes.
    store.save(if (doc.lines.any { it.attachment == att.id }) doc.withoutPicture(att.id).write().let { left.copy(body = it.html, text = it.text) } else left)
    store.deleteFiles(listOf(att))
}
