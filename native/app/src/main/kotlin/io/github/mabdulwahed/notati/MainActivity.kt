package io.github.mabdulwahed.notati

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mabdulwahed.notati.ui.EditorScreen
import io.github.mabdulwahed.notati.ui.NotatiTheme
import io.github.mabdulwahed.notati.ui.NotesScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val store = (application as App).store
        setContent { NotatiTheme { Screens(store) } }
    }
}

@Composable
private fun Screens(store: Store) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var fresh by remember { mutableStateOf<Note?>(null) } // a new note is stored once something is written in it
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Result<Imported>?>(null) }

    val backup = rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            result = withContext(Dispatchers.IO) {
                val zip = File(context.cacheDir, "backup.zip")
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { from -> zip.outputStream().use { from.copyTo(it) } }
                    store.import(zip)
                }.also { zip.delete() }
            }
            busy = false
        }
    }

    val open = openId?.let { id -> store.notes.find { it.id == id } ?: fresh?.takeIf { it.id == id } }
    if (open != null) EditorScreen(store, open) { openId = null }
    else NotesScreen(store.notes, { openId = it.id }, { Note.new().let { fresh = it; openId = it.id } }) { backup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }

    if (busy) AlertDialog({}, {}, text = {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(); Text(stringResource(R.string.opening_backup)) }
    })
    result?.let { r ->
        val close = { result = null }
        AlertDialog(close, { TextButton(close) { Text(stringResource(R.string.ok)) } },
            title = if (r.isSuccess) ({ Text(stringResource(R.string.backup_opened)) }) else null,
            text = {
                Text(r.fold({ i ->
                    stringResource(R.string.backup_counts, "${i.notes}", "${i.files}") + "\n" +
                        if (i.different.isEmpty()) stringResource(R.string.backup_all_same)
                        else stringResource(R.string.backup_some_same, "${i.same}", "${i.notes}") + "\n" + i.different.take(8).joinToString("\n") { "• $it" }
                }, { if (it is NotABackup) stringResource(R.string.not_a_backup) else stringResource(R.string.backup_failed, it.message ?: it.javaClass.simpleName) }))
            })
    }
}
