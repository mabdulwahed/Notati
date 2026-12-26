package io.github.mabdulwahed.notati

import android.content.Context
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import io.github.mabdulwahed.notati.data.add
import io.github.mabdulwahed.notati.data.Place
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Refused
import io.github.mabdulwahed.notati.data.flatten
import io.github.mabdulwahed.notati.data.linksOf
import io.github.mabdulwahed.notati.text.*
import io.github.mabdulwahed.notati.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** What another app hands over. */
class Shared(val title: String, val text: String, val files: List<Uri>) {
    val isEmpty get() = title.isEmpty() && text.isEmpty() && files.isEmpty()

    companion object {
        fun of(intent: Intent): Shared {
            val files = if (intent.action == Intent.ACTION_SEND_MULTIPLE) IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            val texts = intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT) ?: listOfNotNull(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
            val text = texts.joinToString("\n").replace("\r\n", "\n").trim()
            val title = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty().replace(Regex("\\s+"), " ").trim()
            // Only files of an app that lets this one read them, not paths, which could name the app's own.
            return Shared(title, text, files.filter { it.scheme == ContentResolver.SCHEME_CONTENT })
        }
    }
}

/** The note made of it. Its web addresses are links, and its pictures come after the text. */
fun noteOf(title: String, text: String, folderId: String?, files: List<Attachment>): Note {
    val plain = Doc().replace(0, 0, text).doc
    val linked = plain.addresses.fold(plain) { doc, link -> doc.setStyle(Style.LINK, link.start, link.end, true, link.href) }
    val pictures = files.filter { it.isPicture }.map { it.id }
    val (html, words) = (if (pictures.isEmpty()) linked else linked.insertPictures(pictures, linked.text.length).doc).write()
    return Note(title = title.trim(), body = html, text = words, folderId = folderId, attachments = files)
}

/** Asks for the folder of what another app shares, and saves it there without opening Notati. */
class ShareActivity : ComponentActivity() {
    private var saving by mutableStateOf(false)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        speak((base.applicationContext as App).prefs.english)
    }

    override fun onStop() { super.onStop(); (application as App).refreshWidgets() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as App
        val shared = Shared.of(intent)
        if (shared.isEmpty) { say(getString(R.string.nothing_shared)); return finish() }
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { AppState(this, app.store, app.prefs, app.previews, app.pdfs, app.sync, app.lock, scope, listOf(Screen.Home)) }
            NotatiTheme(app.prefs.dark ?: isSystemInDarkTheme(), app.prefs.text) {
                if (app.store.unopened) LaunchedEffect(Unit) { say(getString(R.string.share_failed)); finish() }
                if (app.store.loaded) ShareSheet(state, shared, {
                    val link = linksOf(Doc().replace(0, 0, shared.text).doc).firstOrNull()
                    if (shared.title.isNotEmpty() || shared.files.isNotEmpty() || link == null) withContext(Dispatchers.IO) { titleFor(shared, referrer) }
                    // Without the internet, it is found when Notati is opened.
                    else try { titleOf(link, app.previews.page(link)) } catch (e: Refused) { titleOf(link, null) } catch (e: IOException) { "" }
                }, saving, { if (!saving) finish() }) { title, folder -> save(state, shared, title, folder) }
            }
        }
    }

    private fun save(app: AppState, shared: Shared, title: String, folderId: String?) {
        if (saving) return
        saving = true
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { shared.files.map { uri -> runCatching { app.store.add(contentResolver, uri) }.getOrNull() } }
            val got = files.filterNotNull()
            if (got.isEmpty() && title.isBlank() && shared.text.isEmpty()) { say(getString(R.string.attach_failed)); return@launch finish() }
            val note = noteOf(title, shared.text, folderId, got)
            val saved = runCatching { app.store.save(note); app.store.written() }.isSuccess && !app.store.failed
            if (saved && note.title.isEmpty() && linksOf(note).isNotEmpty()) (application as App).titles.want(note.id)
            if (saved) (application as App).syncAway()
            val place = folderId?.let { app.nameOf(Place.InFolder(it)) } ?: app.inboxName
            say(when {
                !saved -> getString(R.string.share_failed)
                got.size < files.size -> getString(R.string.saved_in, place) + "\n" + getString(R.string.attach_failed)
                else -> getString(R.string.saved_in, place)
            })
            finish()
        }
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}

@Composable
private fun ShareSheet(app: AppState, shared: Shared, titled: suspend () -> String, saving: Boolean, onClose: () -> Unit, onSave: (String, String?) -> Unit) {
    val c = LocalColors.current
    var title by remember { mutableStateOf(shared.title) }
    LaunchedEffect(Unit) { val better = titled(); if (title == shared.title) title = better } // unless something was written already
    var folder by remember { mutableStateOf(app.folderFor(app.prefs.shareFolder)) }
    Sheet(stringResource(R.string.save_to), onClose) {
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) }, singleLine = true, textStyle = LocalTextStyle.current.copy(fontSize = 17.sp, textDirection = byContent()))
        if (shared.text.isNotEmpty()) Text(
            shared.text.take(300), Modifier.fillMaxWidth().padding(4.dp, 10.dp, 4.dp, 0.dp), c.muted, fontSize = sizeOf(shared.text, 15), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(textDirection = byContent()),
        )
        if (shared.files.isNotEmpty()) Row(Modifier.padding(4.dp, 10.dp, 4.dp, 0.dp), Arrangement.spacedBy(6.dp), androidx.compose.ui.Alignment.CenterVertically) {
            Glyph(R.drawable.ic_paperclip, null, c.muted, 18.dp)
            Text(stringResource(R.string.shared_files, "${shared.files.size}"), color = c.muted, fontSize = 15.sp)
        }
        GroupTitle(stringResource(R.string.folder))
        Column(Modifier.weight(1f, fill = false).clip(RoundedCornerShape(18.dp)).background(c.card).verticalScroll(rememberScrollState())) {
            PickRow(app.inboxIcon, app.inboxName, folder == null) { folder = null }
            for ((f, depth) in remember(app.store.folders) { flatten(app.store.folders) }) PickRow(folderIcon(f.icon), f.name, folder == f.id, depth) { folder = f.id }
        }
        Button({ onSave(title, folder) }, Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 48.dp), !saving, colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) {
            Text(stringResource(if (saving) R.string.saving else R.string.save), fontSize = 17.sp)
        }
    }
}
