package io.github.mabdulwahed.notati

import kotlinx.coroutines.CancellationException
import android.util.Log
import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.mabdulwahed.notati.ui.speak
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.data.Place
import io.github.mabdulwahed.notati.data.NotABackup
import io.github.mabdulwahed.notati.data.isLocked
import io.github.mabdulwahed.notati.data.reminder
import io.github.mabdulwahed.notati.data.restoreBackup
import io.github.mabdulwahed.notati.data.saveBackup
import io.github.mabdulwahed.notati.data.takeLocks
import io.github.mabdulwahed.notati.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate

class NotatiActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        speak((base.applicationContext as App).prefs.english)
    }

    /** The browser comes back here from Microsoft's page, and the widgets lead here. */
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); heard(intent) }
    /** What a widget asked for, until it is done. */
    private var wish by mutableStateOf<Intent?>(null)
    private fun heard(intent: Intent?) {
        if (Wish.of(intent) != null || intent?.hasExtra(Wish.NOTE) == true) wish = intent
        intent?.dataString?.let((application as App).sync::returned)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) (application as App).lock.left()
        // After the open note is stored
        window.decorView.post { (application as App).run { syncAway(); refreshWidgets() } }
    }

    override fun onStart() { super.onStart(); (application as App).lock.returned() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as App
        if (savedInstanceState == null) heard(intent)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { app.syncInView() } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { delay(15_000); app.store.retry() } } }
        setContent {
            val dark = app.prefs.dark ?: isSystemInDarkTheme()
            LaunchedEffect(dark) {
                // The phone's bars follow the app, which can be dark while the phone is not.
                val bars = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb()) { dark }
                enableEdgeToEdge(bars, bars)
                window.decorView.setBackgroundColor((if (dark) Dark else Light).page.toArgb())
            }
            NotatiTheme(dark, app.prefs.text) { Screens(app, wish) { wish = null } }
        }
    }
}

private val PAGES = listSaver<List<Screen>, String>({ list -> list.map { it.key } }, { keys -> keys.map(Screen::of) })

@Composable
private fun Screens(application: App, wish: Intent?, onGranted: () -> Unit) {
    val context = LocalContext.current
    val c = LocalColors.current
    val scope = rememberCoroutineScope()
    val store = application.store
    var kept by rememberSaveable(stateSaver = PAGES) { mutableStateOf(application.prefs.firstPages()) }
    val app = remember { AppState(context, store, application.prefs, application.previews, application.pdfs, application.sync, application.lock, scope, kept) }
    LaunchedEffect(app.stack) { kept = app.stack }
    val notSaved = stringResource(R.string.save_failed)
    LaunchedEffect(store.failed) { if (store.failed) { store.failed = false; app.say(notSaved) } }
    val notRead = stringResource(R.string.some_unread)
    LaunchedEffect(store.unread) { if (store.unread) { store.unread = false; app.say(notRead) } }
    val backup = rememberBackup(app)

    // Not while a note is being written, when each moment has notes of its own.
    LaunchedEffect(store.notes, store.fetched) { delay(3000); app.pdfs.look() }
    LaunchedEffect(store.loaded) { if (store.loaded) application.titles.look() }
    // With an account it waits for OneDrive to say what day it is.
    LaunchedEffect(store.loaded) { if (store.loaded && !app.sync.signedIn) store.emptyTrash(Instant.now()) }
    val recovered = stringResource(R.string.recording_recovered)
    LaunchedEffect(store.loaded) { if (store.loaded && application.recorder.recover()) app.say(recovered) }

    val reminders = remember(store.notes) { app.store.notes.mapNotNull { n -> if (n.trashed) null else n.reminder?.let { n.id to it } } }
    LaunchedEffect(store.loaded, reminders) { application.reminders.plan() }

    val lock = app.lock
    val activity = LocalActivity.current!!
    // The list of recent apps shows no picture of a locked one.
    val anyLocked = app.prefs.lockApp || app.prefs.lockedFolders.isNotEmpty() || store.folders.any { it.isLocked }
    LaunchedEffect(anyLocked) { activity.setRecentsScreenshotEnabled(!anyLocked) }
    LaunchedEffect(store.loaded, store.folders) {
        if (store.loaded && app.prefs.lockedFolders.isNotEmpty()) try { app.prefs.dropLocked(store.takeLocks(app.prefs.lockedFolders)) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Notati", "locks wait", e) }
    }
    // Once it was open it stays under the lock, as a note may wait there for a picture from the camera.
    var opened by remember { mutableStateOf(lock.appOpen) }
    if (lock.appOpen) opened = true else LockPage(null, stringResource(R.string.app_locked), { activity.moveTaskToBack(true) }) { lock.openApp(activity) }
    if (store.unopened && opened) return NotOpened { store.load() }
    if (!store.loaded || !opened) return Box(Modifier.fillMaxSize().background(c.page))
    if (app.sync.leftBehind > 0) Confirm(stringResource(R.string.other_account), stringResource(R.string.other_account_what, "${app.sync.leftBehind}"), stringResource(R.string.other_account_go_on), {}, app.sync::signOut, app.sync::goOn)
    LaunchedEffect(wish, lock.appOpen) {
        if (wish == null || !lock.appOpen) return@LaunchedEffect
        val note = wish.getStringExtra(Wish.NOTE)
        if (note == null) Wish.of(wish)?.let(app::grant) else if (store.note(note) != null) { app.home(); app.open(Screen.Editor(note)) }
        onGranted()
    }
    var crashed by remember { mutableStateOf(application.crashes.isNew) }
    if (crashed) CrashQuestion({ application.crashes.tell(); crashed = false }) { context.shareCrash(application.crashes) }
    BackHandler(app.stack.size > 1) { app.back() }
    val pages = rememberSaveableStateHolder()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shown = remember { HashSet<String>() }
    // On its side, the phone has its camera, and may have its buttons, at the sides of the page.
    Box(Modifier.fillMaxSize().background(c.page).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        AnimatedContent(app.stack, transitionSpec = {
            // A page comes in from the side that lines end at, and goes back there.
            val on = targetState.size > initialState.size
            val side = if (rtl) -1 else 1
            (slideInHorizontally(tween(260)) { if (on) side * it else -side * it / 4 } togetherWith slideOutHorizontally(tween(260)) { if (on) -side * it / 4 else side * it })
                .apply { targetContentZIndex = targetState.size.toFloat() }
        }, contentKey = ::pageKey) { stack ->
            val key = pageKey(stack)
            shown += key
            pages.SaveableStateProvider(key) {
                when (val screen = stack.last()) {
                    Screen.Home -> HomeScreen(app)
                    Screen.Search -> SearchScreen(app)
                    Screen.Settings -> SettingsScreen(app, { app.whenOpen { backup.save() } }, backup.open)
                    Screen.Files -> FilesScreen(app)
                    Screen.Reminders -> RemindersScreen(app)
                    is Screen.Notes -> NotesScreen(app, screen.place)
                    is Screen.Editor -> EditorScreen(app, screen.id, stack.getOrNull(stack.size - 2))
                }
            }
        }
        // The place of the page can be in a locked folder.
        val top = app.stack.last()
        val folder = when (top) { is Screen.Notes -> (top.place as? Place.InFolder)?.id; is Screen.Editor -> app.current(top.id)?.folderId; else -> null }
        val closed = folder != null && folder in app.hidden
        if (closed || !lock.appOpen) Box(Modifier.fillMaxSize().background(c.page))
        if (closed && lock.appOpen) key(top.key) { LockPage(app.nameOf(Place.InFolder(folder)).orEmpty(), stringResource(R.string.folder_locked), { app.back(top) }) { lock.openFolders(activity) } }
        // A page that was left starts from its top when it is opened again.
        LaunchedEffect(app.stack) {
            val open = app.stack.indices.map { pageKey(app.stack.take(it + 1)) }.toSet()
            for (key in shown - open) {
                // Once for the page on its way out, which must not keep its state, and once for what was kept when the app went to the background.
                repeat(2) { pages.removeState(key) }
                shown -= key
            }
        }
        // Beside the round button where there is one, and over the tools of a note.
        val besides = when (app.stack.last()) { Screen.Home, Screen.Reminders, is Screen.Notes -> 92.dp; is Screen.Editor -> 72.dp; else -> 18.dp }
        SnackbarHost(app.snackbar, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().imePadding().padding(start = 18.dp, end = besides, bottom = if (app.stack.last() is Screen.Editor) 64.dp else 22.dp)) { Said(it, app.sayIcon) }
    }
}

private fun pageKey(stack: List<Screen>) = "${stack.size}:${stack.last().key}"

/** Instead of a page without notes, which would look as if they were gone. */
@Composable
private fun NotOpened(onRetry: () -> Unit) {
    val c = LocalColors.current
    Column(Modifier.fillMaxSize().background(c.page).safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Text(stringResource(R.string.open_failed), color = c.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(stringResource(R.string.open_failed_what), color = c.muted, fontSize = 16.sp, textAlign = TextAlign.Center)
        Button(onRetry, Modifier.height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.try_again), fontSize = 17.sp) }
    }
}

@Composable
private fun CrashQuestion(onClose: () -> Unit, onShare: () -> Unit) = AlertDialog(
    onClose, { TextButton({ onClose(); onShare() }) { AsOnPage { Text(stringResource(R.string.crash_share)) } } }, dismissButton = { TextButton(onClose) { AsOnPage { Text(stringResource(R.string.crash_not_now)) } } },
    title = { AsOnPage { Text(stringResource(R.string.crash_title)) } }, text = { AsOnPage { Text(stringResource(R.string.crash_what)) } },
)

private class Backup(val save: () -> Unit, val open: () -> Unit)

/** Saves and opens backups, with what is on the way and how it went shown over the page. */
@Composable
private fun rememberBackup(app: AppState): Backup {
    val context = app.context
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<Int?>(null) }
    var result by remember { mutableStateOf<Pair<String?, String>?>(null) }
    fun failed(e: Throwable) = null to if (e is NotABackup) context.getString(R.string.not_a_backup) else context.getString(R.string.backup_failed, e.message ?: e.javaClass.simpleName)
    fun lines(vararg counts: Pair<Int, Int>) = counts.filter { it.second > 0 }.joinToString("\n") { (text, n) -> context.getString(text, "$n") }

    val saver = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = R.string.backup_saving
        val (notes, folders, labels) = Triple(app.store.notes, app.store.folders, app.store.labels)
        scope.launch {
            result = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { app.store.saveBackup(it, notes, folders, labels) } }
                    // Half a file would look like a backup.
                    .onFailure { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }
            }.fold({ missing -> context.getString(R.string.backup_saved) to listOf(app.countText(notes.size), lines(R.string.backup_missing to missing)).filter { it.isNotEmpty() }.joinToString("\n") }, ::failed)
            busy = null
        }
    }
    val opener = rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = R.string.backup_opening
        scope.launch {
            result = withContext(Dispatchers.IO) {
                val zip = File(context.cacheDir, "backup.zip")
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { from -> zip.outputStream().use { from.copyTo(it) } }
                    app.store.restoreBackup(zip).await()
                }.also { zip.delete() }
            }.fold({ r ->
                context.getString(R.string.backup_opened) to (context.getString(R.string.backup_added, "${r.added}") + "\n" +
                    lines(R.string.backup_same to r.same, R.string.backup_in_history to r.inHistory, R.string.backup_missing to r.missing)).trim()
            }, ::failed)
            busy = null
        }
    }

    busy?.let {
        AlertDialog({}, {}, text = { AsOnPage { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { CircularProgressIndicator(); Text(stringResource(it)) } } })
    }
    result?.let { (title, text) ->
        val close = { result = null }
        AlertDialog(close, { TextButton(close) { AsOnPage { Text(stringResource(R.string.ok)) } } }, title = title?.let { { AsOnPage { Text(it) } } }, text = { AsOnPage { Text(text) } })
    }
    return Backup({ saver.launch("notati-${LocalDate.now()}.zip") }) { opener.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }
}
