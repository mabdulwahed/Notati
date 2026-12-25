package io.github.mabdulwahed.notati.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.Wish
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.onlyLink
import io.github.mabdulwahed.notati.data.reminder
import io.github.mabdulwahed.notati.draw.*
import io.github.mabdulwahed.notati.editor.LinkedNote
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private enum class Panel { NONE, ATTACH, FORMAT }

private data class Picking(val instead: Mark?)

/** `behind` is the page the note was opened from. */
@Composable
fun EditorScreen(app: AppState, id: String, behind: Screen?) {
    val c = LocalColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = Screen.Editor(id)
    val note = app.current(id)
    val fresh = rememberSaveable { app.fresh?.id == id && app.store.note(id) == null }
    // In other colours the views are made again, from what was written until then.
    val last = remember { arrayOfNulls<OpenNote>(1) }
    val open = remember(c, app.prefs.text, app.store.arrivals[id]) { last[0]?.save(); app.current(id)?.let { OpenNote(context, app, it, c, scope) }.also { last[0] = it } }
    // After a while in the background, an empty new note is gone.
    val gone = open == null || note == null
    LaunchedEffect(gone) { if (gone) app.back(me) }
    if (open == null || note == null) return Box(Modifier.fillMaxSize().background(c.card))
    val begin = remember { app.begins(id) }
    if (fresh && note.isEmpty && (begin == null || begin == Wish.WRITE)) LaunchedEffect(Unit) { open.start() }
    var menu by remember { mutableStateOf(false) }
    // While writing, undo and redo are in the place of the share button. Opening the menu ends the writing, so it is seen before.
    var shareInMenu by remember { mutableStateOf(false) }
    var move by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf(false) }
    /** The tools above the keyboard are away until they are asked for in a note, as they take from the page. */
    var toolsAway by rememberSaveable { mutableStateOf(true) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var labels by remember { mutableStateOf(false) }
    SideEffect { open.onLabels = { panel = Panel.NONE; open.save(); open.rest(); labels = true } }
    var reminding by remember { mutableStateOf(false) }
    val reminderHelp = rememberReminderHelp(app)
    SideEffect { open.onReminder = { panel = Panel.NONE; open.save(); open.rest(); reminding = true } }
    var versions by remember { mutableStateOf(false) }
    SideEffect { open.onVersions = { panel = Panel.NONE; open.save(); open.rest(); versions = true } }
    var held by remember { mutableStateOf<Attachment?>(null) }
    SideEffect { open.onHold = { held = it } }
    var heldLink by remember(open) { mutableStateOf<Mark?>(null) }
    SideEffect { open.onHoldLink = { heldLink = it }; open.body.heldLink = heldLink }
    var link by remember { mutableStateOf(false) }
    var tableMenu by remember { mutableStateOf(false) }
    SideEffect { open.onHoldCell = { open.keyboard(false); tableMenu = true } }
    /** The note to link to is being chosen, in place of the link if there is one. */
    var picking by remember { mutableStateOf<Picking?>(null) }
    var inTrash by remember { mutableStateOf<Note?>(null) }
    var at by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(open) { if (at > 0) open.view.post { open.view.scrollTo(0, at) } }
    /** Opens another note over this one. The one that is under this already is gone back to. */
    fun go(to: String, trashed: Boolean = false) {
        val note = app.current(to) ?: return
        if (note.trashed && !trashed && app.linked(to).state == LinkedNote.State.TRASHED) { inTrash = note; return }
        panel = Panel.NONE
        open.endRecording(); open.save(); open.keyboard(false)
        at = open.view.scrollY
        if (behind == Screen.Editor(to)) app.back(me) else app.open(Screen.Editor(to))
    }
    SideEffect { open.onOpenNote = { go(it) } }
    val pictures = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { open.attach(it) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { open.attach(it) }
    var taken by rememberSaveable { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(Camera) { done -> if (done) open.attachFromCamera(File(taken)) }
    fun takePicture() {
        panel = Panel.NONE
        val file = open.fileForCamera()
        taken = file.path
        try { camera.launch(context.uriFor(file)) } catch (e: ActivityNotFoundException) { context.toast(R.string.no_app) }
    }

    val scan = rememberScanner { open.attachScan(it) }
    val recorder = (context.applicationContext as App).recorder
    val incoming = (context.applicationContext as App).incoming
    /** A new note that nothing was put in. One that a file is on its way to is not left empty. */
    fun unused() = if (fresh && !incoming.isFor(id)) app.store.note(id)?.takeIf { it.isEmpty } else null
    val microphone = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if (allowed) open.record()
        else {
            context.toast(R.string.mic_denied)
            // Android does not ask again after a second no.
            if ((context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false) context.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    DisposableEffect(open) {
        val into = { note: String, att: Attachment -> (note == id).also { if (it) open.add(att) } }
        recorder.intoOpenNote = into
        val files = { note: String, files: List<Attachment> -> (note == id).also { if (it) open.take(files) } }
        incoming.intoOpenNote = files
        onDispose {
            if (recorder.intoOpenNote === into) recorder.intoOpenNote = null
            if (incoming.intoOpenNote === files) incoming.intoOpenNote = null
        }
    }

    DisposableEffect(open) {
        val application = context.applicationContext as App
        val store = { changed: String -> if (changed == id) open.save() }
        application.beforeNoteChanges = store
        application.sync.writing = true
        onDispose { if (application.beforeNoteChanges === store) { application.beforeNoteChanges = {}; application.sync.writing = false } }
    }
    // The page to draw on, and the picture it was opened from or last stored as.
    var sketch by remember { mutableStateOf<Sketch?>(null) }
    var drawn by remember { mutableStateOf<Attachment?>(null) }
    var kept by remember { mutableStateOf(emptyList<Stroke>()) }
    var notDrawn by remember { mutableStateOf(false) }
    fun draw(att: Attachment?) {
        if (sketch != null) return
        panel = Panel.NONE
        open.save(); open.rest()
        if (att == null) { drawn = null; kept = emptyList(); sketch = Sketch(kept); return }
        context.withFile(app.store, att) { file -> scope.launch {
            val strokes = withContext(Dispatchers.IO) { readDrawing(file) } ?: return@launch context.openFile(app.store, att)
            drawn = att; kept = strokes; sketch = Sketch(strokes)
        } }
    }
    val now by rememberUpdatedState(open)
    val keeping = remember { Mutex() }
    var storing by remember { mutableStateOf<Job?>(null) }
    /** Stores what is on the page, also when the app is left with it open. */
    fun keepDrawing(close: Boolean = false) {
        val page = sketch ?: return
        val strokes = page.strokes
        storing = scope.launch {
            keeping.withLock {
                try { if (strokes !== kept) { drawn = now.putDrawing(drawn, strokes); kept = strokes } } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    // The phone may be full. What was drawn is only on this page, so it stays open.
                    Log.e("Editor", "the drawing was not saved", e)
                    if (sketch === page) notDrawn = true
                    return@withLock
                }
                if (close && sketch === page) sketch = null
            }
        }
    }
    SideEffect { open.onDraw = ::draw }
    LaunchedEffect(Unit) {
        when (begin) {
            Wish.DRAW -> draw(null)
            Wish.RECORD -> if (recorder.noteId == null) microphone.launch(Manifest.permission.RECORD_AUDIO)
            Wish.SCAN -> { open.storeEmpty(); scan() }
            else -> Unit
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keepDrawing() }
    if (!note.trashed && app.prefs.penOpens) PenPulled { out -> if (out) draw(null) else if (sketch?.strokes?.isEmpty() == true && drawn == null) sketch = null }
    LaunchedEffect(open, app.store.fetched) { open.lookAgain() }
    LaunchedEffect(open, open.changes) { if (open.changes > 0) { delay(600); open.save() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { (context.applicationContext as App).player.pause(); open.save() }
    DisposableEffect(open) { onDispose { open.close() } }
    // A new note can also be left without its back button, as when a widget asks for another one. While a page lies over it, it stays.
    DisposableEffect(Unit) { onDispose { if (me !in app.stack) unused()?.let { app.store.deleteForever(listOf(it)) } } }
    fun leave() {
        storing?.takeIf { it.isActive }?.let { job -> scope.launch { job.join(); leave() }; return } // a drawing that was just finished
        open.endRecording()
        open.save()
        open.keyboard(false)
        app.back(me)
        if (fresh) unused()?.let { app.store.deleteForever(listOf(it)) } ?: app.store.note(id)?.let { if (onlyLink(it) != null) (context.applicationContext as App).titles.want(id) }
    }
    fun toggle(to: Panel) {
        val was = panel
        panel = if (was == to) Panel.NONE else to
        // Formatting takes the keyboard's place. The row for attaching leaves the keyboard as it is.
        if (to == Panel.FORMAT) open.keyboard(panel == Panel.NONE) else if (was == Panel.FORMAT) open.keyboard(true)
    }
    // Without the keyboard nothing is written, so the cursor goes with it. It may only be away for another keyboard to come.
    @OptIn(ExperimentalLayoutApi::class)
    val keyboard = WindowInsets.isImeVisible
    var hadKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(keyboard) {
        if (hadKeyboard && !keyboard && panel != Panel.FORMAT && !link) { delay(500); open.rest() }
        hadKeyboard = keyboard
    }
    BackHandler { if (panel != Panel.NONE) panel = Panel.NONE else leave() }

    val sketching = sketch
    if (sketching != null) {
        DrawPage(sketching, app.prefs) { keepDrawing(close = true) }
        if (notDrawn) Confirm(stringResource(R.string.drawing_not_saved), stringResource(R.string.drawing_not_saved_what), stringResource(R.string.close_without_saving), { notDrawn = false }) { sketch = null }
    }
    else Column(Modifier.fillMaxSize().background(c.note(note.color, page = true)).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val place = (behind as? Screen.Notes)?.place
            BackButton(place?.let { app.nameOf(it) } ?: (behind as? Screen.Editor)?.let { context.nameOfLinked(app.store, it.id, app.hidden) } ?: stringResource(when (behind) { Screen.Search -> R.string.search_results; Screen.Files -> R.string.attachment; Screen.Reminders -> R.string.reminders; else -> R.string.app_title }), Modifier.weight(1f), ::leave)
            if (note.trashed) {
                GlyphButton(R.drawable.ic_rotate_ccw, stringResource(R.string.restore)) { app.restore(listOf(note)); leave() }
                GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete_forever), tint = c.red) { forever = true }
            } else {
                if (open.writing) {
                    GlyphButton(R.drawable.ic_undo_2, stringResource(R.string.undo), enabled = open.state.canUndo) { open.body.undo() }
                    GlyphButton(R.drawable.ic_redo_2, stringResource(R.string.redo), enabled = open.state.canRedo) { open.body.redo() }
                } else {
                    GlyphButton(if (note.pinned) R.drawable.ic_pin_filled else R.drawable.ic_pin, stringResource(if (note.pinned) R.string.unpin else R.string.pin)) {
                        open.save()
                        app.current(id)?.let { app.keep(it.copy(pinned = !it.pinned, archived = it.archived && it.pinned)) }
                    }
                    GlyphButton(R.drawable.ic_share, stringResource(R.string.share)) { open.share() }
                }
                GlyphButton(R.drawable.ic_circle_ellipsis, stringResource(R.string.note_menu)) { shareInMenu = open.writing; panel = Panel.NONE; open.save(); open.rest(); menu = true }
            }
        }
        HorizontalDivider(color = c.line)
        Box(Modifier.weight(1f).clipToBounds()) {
            key(open) {
                AndroidView({ (open.view.parent as? ViewGroup)?.removeView(open.view); open.view }, Modifier.fillMaxSize(), update = {
                    @SuppressLint("ClickableViewAccessibility")
                    val touch = View.OnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP) panel = Panel.NONE; false }
                    open.title.setOnTouchListener(touch); open.body.setOnTouchListener(touch)
                    open.makeRoomBelow(toolsAway)
                })
            }
            if (!note.trashed && open.cell == null) Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.End) {
                AnimatedVisibility(panel == Panel.ATTACH, enter = fadeIn(tween(150)) + slideInVertically(tween(200)) { it / 3 }, exit = fadeOut(tween(120)) + slideOutVertically(tween(150)) { it / 3 }) {
                    AttachPanel(
                        Modifier,
                        ::takePicture,
                        { panel = Panel.NONE; open.storeEmpty(); pictures.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        { panel = Panel.NONE; open.storeEmpty(); files.launch(arrayOf("*/*")) },
                        { panel = Panel.NONE; open.storeEmpty(); scan() },
                        { panel = Panel.NONE; if (recorder.noteId == null) microphone.launch(Manifest.permission.RECORD_AUDIO) },
                        { draw(null) },
                    )
                }
                // The two are at the same place here and in the bar of tools.
                if (toolsAway) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val floating = Modifier.clip(RoundedCornerShape(14.dp)).background(c.card).background(c.muted.copy(alpha = .2f))
                    GlyphButton(R.drawable.ic_type, stringResource(R.string.tools_back), floating, tint = c.text, glyph = 22.dp) { toolsAway = false }
                    GlyphButton(R.drawable.ic_paperclip, stringResource(R.string.attach), floating, panel == Panel.ATTACH, tint = c.accent, glyph = 22.dp) { toggle(Panel.ATTACH) }
                }
            }
        }
        if (!note.trashed) {
            if (panel == Panel.FORMAT && open.cell == null) FormatPanel(open, { link = true }, { panel = Panel.NONE; open.addTable() }, { panel = Panel.NONE; picking = Picking(null) }) { toggle(Panel.FORMAT) }
            if (recorder.noteId == id) { HorizontalDivider(color = c.line); RecordingBar(recorder, open::endRecording) }
            if (open.cell != null) TableBar(open) { open.onHoldCell() }
            else if (toolsAway) Spacer(Modifier.navigationBarsPadding())
            else {
                HorizontalDivider(color = c.line)
                Row(Modifier.fillMaxWidth().background(c.page).navigationBarsPadding().padding(4.dp), Arrangement.SpaceAround) {
                    val s = open.state
                    val body = open.body
                    @Composable
                    fun RowScope.Tool(icon: Int, name: Int, on: Boolean = false, tint: Color = c.text, onClick: () -> Unit) =
                        GlyphButton(icon, stringResource(name), Modifier.weight(1f, fill = false), on, tint = tint, onClick = onClick)
                    Tool(R.drawable.ic_chevron_down, R.string.tools_away, tint = c.muted) { if (panel != Panel.NONE) toggle(panel); toolsAway = true }
                    Tool(R.drawable.ic_list_checks, R.string.tasks, s.list == ListKind.TASKS) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.TASKS, a, b) } }
                    Tool(R.drawable.ic_bold, R.string.bold, Style.BOLD in s.styles) { body.start(); body.toggle(Style.BOLD) }
                    Tool(R.drawable.ic_italic, R.string.italic, Style.ITALIC in s.styles) { body.start(); body.toggle(Style.ITALIC) }
                    Tool(R.drawable.ic_heading, R.string.heading, s.heading > 0) { body.start(); body.change { d, a, b -> d.setHeading(if (s.heading > 0) 0 else 2, a, b) } }
                    Tool(R.drawable.ic_list, R.string.bullets, s.list == ListKind.BULLETS) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.BULLETS, a, b) } }
                    Tool(R.drawable.ic_type, R.string.format, panel == Panel.FORMAT) { body.start(); toggle(Panel.FORMAT) }
                    Tool(R.drawable.ic_paperclip, R.string.attach, panel == Panel.ATTACH, c.accent) { toggle(Panel.ATTACH) }
                }
            }
        }
    }
    if (menu) NoteMenu(
        note, { menu = false }, { color -> app.current(id)?.let { app.keep(it.copy(color = color)) } },
        onQuick = { app.current(id)?.let { n -> if (app.store.note(id) == null) app.keep(n.copy(quick = !n.quick)) else app.quick(listOf(n), !n.quick) } },
        onMove = { move = true },
        // There is nothing to copy or put away in an empty note, which may not be stored yet.
        onCopy = if (note.isEmpty) null else ({ open.endRecording(); open.save(); app.store.note(id)?.let(app::duplicate) }),
        onShare = if (note.isEmpty || !shareInMenu) null else open::share,
        onArchive = if (note.isEmpty) null else ({ open.endRecording(); open.save(); app.store.note(id)?.let { app.archive(listOf(it), !it.archived) }; leave() }),
        onDelete = {
            open.endRecording()
            open.save()
            // Leaving removes a new one that is still empty. An older one can be empty too.
            app.store.note(id)?.takeIf { !fresh || !it.isEmpty }?.let { app.trash(listOf(it)) }
            leave()
        },
    )
    if (move) FolderPicker(app, stringResource(R.string.move), setOf(note.folderId?.takeIf { f -> app.store.folders.any { it.id == f } }), { move = false }) { to -> app.current(id)?.let { app.keep(it.copy(folderId = to)) } }
    if (versions) VersionsSheet(app, note, open::picture, { versions = false }) { version ->
        versions = false
        open.save()
        app.store.restore(version)
        context.toast(R.string.version_restored)
    }
    if (labels) NoteLabelsSheet(app, note.labels, { labels = false }) { label -> app.current(id)?.let { if (label !in it.labels) app.prefs.usedLabel(label); app.keep(it.copy(labels = it.labels.toggled(label))) } }
    if (tableMenu) TableSheet(open) { tableMenu = false }
    if (reminding) ReminderSheet(note.reminder, { reminding = false }, { app.current(id)?.let(app::finish) }) { to ->
        app.remind(id, to)
        if (to != null) reminderHelp()
    }
    held?.let { att -> FileMenu(app, att, { held = null }) { open.remove(att) } }
    heldLink?.let { held ->
        if (held.noteId == null) LinkMenu(open, held, note.trashed) { heldLink = null }
        else NoteLinkMenu(open, held, note.trashed, { heldLink = null }, { go(held.noteId!!) }) { picking = Picking(held) }
    }
    picking?.let { (instead) -> NotePicker(app, id, { picking = null }) { open.linkTo(it, instead) } }
    inTrash?.let { gone -> Sheet(context.nameOf(gone), { inTrash = null }) {
        Text(stringResource(R.string.in_trash_hint), Modifier.padding(start = 4.dp, bottom = 14.dp), c.muted, fontSize = 16.sp)
        CardColumn {
            MenuRow(R.drawable.ic_rotate_ccw, stringResource(R.string.restore)) { inTrash = null; app.restore(listOf(gone)) }
            MenuRow(R.drawable.ic_notebook_text, stringResource(R.string.open_to_read)) { inTrash = null; go(gone.id, trashed = true) }
        }
    } }
    if (forever) Confirm(stringResource(R.string.delete_forever_confirm), null, stringResource(R.string.delete_forever), { forever = false }) { app.back(me); app.store.deleteForever(listOf(note)) }
    if (link) LinkSheet(open.state.link, { link = false }) { href ->
        link = false
        open.body.edit { d, a, b ->
            val old = d.linkAt(a)?.takeIf { it.noteId == null }
            when {
                href == null -> Edited(if (old == null) d else d.setStyle(Style.LINK, old.start, old.end, false), a, b)
                a != b -> Edited(d.setStyle(Style.LINK, a, b, true, toUrl(href)), a, b)
                old != null -> Edited(d.setStyle(Style.LINK, old.start, old.end, true, toUrl(href)), a)
                else -> d.replace(a, a, href, emptySet()).let { it.copy(doc = it.doc.setStyle(Style.LINK, a, a + href.length, true, toUrl(href))) }
            }
        }
    }
}

/** A tool pressed before the text was touched works at its end. */
private fun NoteEditText.start() { if (!hasFocus()) { requestFocus() } }

/** Hears when a Samsung phone's pen is pulled out of it or put back. Samsung does not document this, so another phone, or a later one, may say nothing. */
@Composable
private fun PenPulled(onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val now by rememberUpdatedState(onChange)
    LifecycleResumeEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (!isInitialStickyBroadcast && i.hasExtra("penInsert")) now(!i.getBooleanExtra("penInsert", true)) }
        }
        context.registerReceiver(receiver, IntentFilter("com.samsung.pen.INSERT"), Context.RECEIVER_EXPORTED)
        onPauseOrDispose { context.unregisterReceiver(receiver) }
    }
}

/** The phone's own camera app, which needs no permission here. It is allowed to write to the one file it is given. */
private object Camera : TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri(null, input)
        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
