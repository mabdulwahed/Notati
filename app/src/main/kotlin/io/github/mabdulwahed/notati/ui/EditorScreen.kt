package io.github.mabdulwahed.notati.ui

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.runtime.saveable.rememberSaveable
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import android.Manifest
import android.app.Activity
import android.provider.Settings
import io.github.mabdulwahed.notati.App
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Link
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Preview
import io.github.mabdulwahed.notati.data.linkOf
import io.github.mabdulwahed.notati.data.onlyLink
import io.github.mabdulwahed.notati.data.reminder
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.Wish
import io.github.mabdulwahed.notati.draw.*
import io.github.mabdulwahed.notati.editor.Cell
import io.github.mabdulwahed.notati.editor.CellEditor
import io.github.mabdulwahed.notati.editor.EditorState
import io.github.mabdulwahed.notati.editor.LinkPreview
import io.github.mabdulwahed.notati.editor.LinkedNote
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

private enum class Panel { NONE, ATTACH, FORMAT }

private data class Picking(val instead: Mark?)

/** An open note: its fields, and the views its text is written in. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class OpenNote(private val context: Context, private val app: AppState, note: Note, private val colors: Colors, private val scope: CoroutineScope) {
    private val id = note.id
    private val store = app.store
    private val readOnly = note.trashed
    private val look = app.prefs.text
    var attachments by mutableStateOf(note.attachments)
        private set
    var state by mutableStateOf(EditorState())
        private set
    var doc by mutableStateOf(Doc())
        private set
    var writing by mutableStateOf(false)
        private set
    /** Counts the changes, so that waiting to save starts again with each. */
    var changes by mutableIntStateOf(0)
        private set
    private var bodyChanged = false
    /** The text as it was last saved. */
    private var stored = Doc()
    private val pageRtl = context.resources.getBoolean(R.bool.rtl)
    private val density = context.resources.displayMetrics.density
    private val loading = HashSet<String>()

    /** The cards that links have in the text, by the keys of their pages. */
    private val previews = HashMap<String, LinkPreview>()

    /** Small copies, until the pictures come from OneDrive. */
    private val small = HashMap<String, Bitmap>()

    val title = EditText(context)
    val body = NoteEditText(context, colors.editor, look)
    val view = ScrollView(context)
    /** The text, and the field for the cells of its tables. */
    val cells = CellEditor(context, body, pageRtl)
    var cell by mutableStateOf<Cell?>(null)
        private set

    init {
        fun dp(n: Int) = (n * density).toInt()
        title.apply {
            background = null
            setPadding(0, 0, 0, dp(6))
            sizeTitle(note.title)
            if (look.paired) typeface = pairedTypeface(context, 700) else setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(colors.editor.text); setHintTextColor(colors.editor.faint)
            hint = context.getString(R.string.title)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            setHorizontallyScrolling(false); maxLines = 6
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textDirection = if (pageRtl) View.TEXT_DIRECTION_FIRST_STRONG_RTL else View.TEXT_DIRECTION_FIRST_STRONG_LTR
            gravity = Gravity.START
            setText(note.title)
            if (readOnly) { keyListener = null; showSoftInputOnFocus = false; isCursorVisible = false }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) { sizeTitle(s); body.startRtl = rtlOf(s); changes++ }
            })
            setOnEditorActionListener { _, _, _ -> body.requestFocus(); body.setSelection(0); true }
        }
        body.apply {
            startRtl = rtlOf(note.title)
            pictureOf = ::picture
            onEdit = { this@OpenNote.doc = it; bodyChanged = true; bringBack(); changes++ }
            onState = { this@OpenNote.state = it }
            noteOf = app::linked
            onRestoreNote = { app.store.note(it)?.let { n -> app.restore(listOf(n)) } }
            onOpenLink = { href -> noteIdOf(href)?.let(this@OpenNote.onOpenNote) ?: context.start(Intent(Intent.ACTION_VIEW, Uri.parse(toUrl(href)))) }
            onOpenPicture = { id -> attachments.find { it.id == id }?.let { att -> if (att.isDrawing && !this@OpenNote.readOnly) onDraw(att) else context.openFile(store, att) } }
            drawable = { id -> !this@OpenNote.readOnly && attachments.any { it.id == id && it.isDrawing } }
            onHoldLink = { this@OpenNote.onHoldLink(it) }
            previewOf = { href -> linkOf(href)?.let { this@OpenNote.previews[it.key] } }
            onHoldPicture = { id -> attachments.find { it.id == id }?.let(::hold) }
            load(parseHtml(note.body, ::inText).nameLinks(::linkedName))
            if (!note.trashed) emptyHint = context.getString(R.string.write_here)
            readOnly = note.trashed
        }
        doc = body.doc; stored = body.doc
        val focus = View.OnFocusChangeListener { _, _ -> writing = title.hasFocus() || cells.hasFocus() }
        title.onFocusChangeListener = focus; body.onFocusChangeListener = focus
        cells.onFocus = { focus.onFocusChange(cells, cells.hasFocus()) }
        cells.onCell = { cell = it }
        body.onHoldCell = { cells.open(it); onHoldCell() }
        body.beyond = 18 * density
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (pageRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(dp(18), 0, dp(18), dp(24))
            // Focus rests here, so opening a note does not bring up the keyboard.
            isFocusableInTouchMode = true
            // A tap on the empty part of the page writes at the end.
            setOnClickListener { body.requestFocus(); body.setSelection(body.doc.text.length); if (!readOnly) keyboard(true) }
            addView(ComposeView(context).apply { setContent { NotatiTheme(colors.dark, look) { Meta() } } }, MATCH_PARENT, WRAP_CONTENT)
            addView(title, MATCH_PARENT, WRAP_CONTENT)
            addView(ComposeView(context).apply { setContent { NotatiTheme(colors.dark, look) { Labels() } } }, MATCH_PARENT, WRAP_CONTENT)
            // A wide table goes on to the edges of the page.
            clipChildren = false; clipToPadding = false
            addView(cells, MATCH_PARENT, WRAP_CONTENT)
            addView(ComposeView(context).apply { setContent { NotatiTheme(colors.dark, look) { Column { Pages(); Notes(); Files(); if (!readOnly) Mentions(app, this@OpenNote.id) { onOpenNote(it) } } } } }, MATCH_PARENT, WRAP_CONTENT)
        }
        view.apply { isFillViewport = true; layoutDirection = if (pageRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR; addView(column, MATCH_PARENT, WRAP_CONTENT) }
    }

    private fun rtlOf(s: CharSequence) = s.firstNotNullOfOrNull { io.github.mabdulwahed.notati.editor.isRtl(it) } ?: pageRtl
    private fun sizeTitle(s: CharSequence) = title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * (if (rtlOf(s)) look.arabic else look.english) / 100)
    private fun inText(id: String) = attachments.any { it.id == id && it.isPicture }

    /** Asks for what was written here before. */
    var onVersions: () -> Unit = {}

    @Composable
    private fun Meta() {
        val c = LocalColors.current
        val words = remember(doc) { doc.words.replace(ATOM, ' ').split(Regex("\\s+")).count { it.isNotEmpty() } }
        val letters = remember(doc) { doc.words.count { it != '\n' && it != '\t' && it != ATOM } }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.versions), role = Role.Button) { onVersions() }.heightIn(min = 48.dp).padding(end = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_history, null, c.accent, 16.dp)
                Text(stringResource(R.string.last_edit, dateText(LocalContext.current, app.current(id)?.updatedAt ?: "", false)), color = c.muted, fontSize = 13.sp)
            }
            Text(stringResource(R.string.counts, "$words", "$letters"), color = c.muted, fontSize = 13.sp)
        }
    }

    /** Asks for the menu of the table that is being written in. */
    var onHoldCell: () -> Unit = {}

    /** Puts an empty table in the text, and starts to write in it. */
    fun addTable() {
        val table = Table(newId(), List(3) { List(3) { "" } })
        body.edit { d, _, b -> d.insertTable(table, b) }
        // Its place is known once the page was laid out.
        body.post { cells.open(Cell(table.id, 0, 0)) }
    }

    /** Asks for the sheet where the note's labels are chosen. */
    var onLabels: () -> Unit = {}

    /** Asks for the sheet where its reminder is set. */
    var onReminder: () -> Unit = {}

    /** The note's labels and its reminder, and buttons to add them, under its title. */
    @Composable
    private fun Labels() {
        val c = LocalColors.current
        val now = app.current(id)
        val labels = store.labels.filter { it.id in now?.labels.orEmpty() }
        if (labels.isEmpty() && readOnly) return
        val add = stringResource(R.string.add_label)
        val back = c.muted.copy(alpha = .14f)
        // The rows take the touch, as what is in them is smaller than a finger.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                Modifier.clip(RoundedCornerShape(12.dp)).clickable(!readOnly, role = Role.Button) { onLabels() }.then(if (readOnly) Modifier else Modifier.semantics { contentDescription = add }).heightIn(min = 48.dp),
                Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterVertically,
            ) {
                for (l in labels) Chip(R.drawable.ic_tag, l.name, c.labelText(l.color), labelColor(l.color).copy(alpha = .16f))
                if (!readOnly) Chip(R.drawable.ic_plus, stringResource(R.string.a_label), c.text, back)
            }
            if (!readOnly) Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onReminder() }.heightIn(min = 48.dp), Alignment.Center) {
                val reminder = now?.reminder
                if (reminder != null) ReminderChip(reminder) else Chip(R.drawable.ic_plus, stringResource(R.string.a_reminder), c.text, back)
            }
        }
    }

    /** Finds out what the pages say whose links are shown as cards. */
    @Composable
    private fun Pages() {
        val links = remember(doc) { doc.lines.indices.mapNotNull { doc.cardOf(it) }.mapNotNull { linkOf(it.href!!) }.distinctBy { it.key } }
        LaunchedEffect(links) { if (writing) delay(2000); app.previews.want(links) } // an address may still be being typed
        for (link in links) key(link.key) { app.previews[link]?.let { page -> LaunchedEffect(page) { show(link, page) } } }
    }

    private suspend fun show(link: Link, page: Preview) {
        val picture = page.picture?.let { withContext(Dispatchers.IO) { readPicture(it, 480) } }
        previews[link.key] = LinkPreview(nameOfPage(context, link, page), picture, siteOfPage(link, page))
        body.refresh()
    }

    /** Asks to open another note. */
    var onOpenNote: (String) -> Unit = {}
    private fun linkedName(note: String) = context.nameOfLinked(store, note, app.hidden)

    /** Keeps the links to other notes as those are: one can be renamed by OneDrive, brought back, or locked while this page is open. */
    @Composable
    private fun Notes() {
        val linked = doc.noteLinks.map { it.noteId!! }.distinct()
        if (linked.isEmpty()) return
        val now = linked.map { linkedName(it) to app.linked(it) }
        val first = remember { arrayOf(true) }
        LaunchedEffect(now) {
            if (first[0]) { first[0] = false; return@LaunchedEffect }
            save()
            body.nameLinks(::linkedName)
            doc = body.doc; stored = body.doc
        }
    }

    /** Puts a link to a note in the text, or leads one that is there to it. */
    fun linkTo(note: Note, instead: Mark?) {
        val name = context.nameOf(note)
        body.edit { d, a, b -> if (instead != null && instead in d.marks) Edited(d.relink(instead, note.id, name), minOf(a, instead.start)) else d.insertNoteLink(note.id, name, b) }
    }

    /** Asks for the menu of a link. */
    var onHoldLink: (Mark) -> Unit = {}

    fun shareLink(href: String) = context.start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, href), null))

    @Composable
    private fun Files() {
        val c = LocalColors.current
        val placed = doc.lines.mapNotNull { it.attachment }.toSet()
        val files = attachments.filter { it.id !in placed }
        if (files.isEmpty()) return
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(R.drawable.ic_paperclip, null, c.muted, 18.dp)
                Text(stringResource(R.string.files), color = c.muted, fontSize = 15.sp)
            }
            for (att in files) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp)).combinedClickable(onLongClick = { hold(att) }) { if (att.isSound) play(att) else context.openFile(store, att) }.padding(12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                if (att.isSound) { SoundRow(player, att) { play(att) }; return@Row }
                FileIcon(att)
                Column(Modifier.weight(1f)) {
                    Text(att.name, color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(sizeText(LocalContext.current, att.size), color = c.muted, fontSize = 13.sp)
                }
            }
        }
    }

    private val player = (context.applicationContext as App).player
    private val recorder = (context.applicationContext as App).recorder

    private fun play(att: Attachment) {
        if (recorder.noteId != null) return context.toast(R.string.recording) // it would be recorded too
        // Another app may play what the phone can't by itself.
        context.withFile(store, att) { if (!player.toggle(att.id, it)) context.openFile(store, att) }
    }

    fun record() {
        player.pause()
        storeEmpty()
        val at = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ROOT))
        if (!recorder.start(id, context.getString(R.string.recording_name, at) + ".m4a")) context.toast(R.string.record_failed)
    }

    fun endRecording() { if (recorder.noteId == id && !recorder.finish()) context.toast(R.string.record_empty) }

    fun add(att: Attachment) {
        attachments = attachments + att
        changes++
        // The files are at the end, which can be far below a long text.
        view.postDelayed({ view.smoothScrollTo(0, view.getChildAt(0).height) }, 200)
    }

    /** Asks for the page to draw on, with a drawing of this note. */
    var onDraw: (Attachment) -> Unit = {}

    /** Puts a drawing in the text, in the place of the one it was made from. Null if everything in that was rubbed out. */
    suspend fun putDrawing(old: Attachment?, strokes: List<Stroke>): Attachment? {
        if (strokes.isEmpty()) { old?.let(::remove); save(); return null }
        val new = withContext(Dispatchers.IO) {
            val file = File(context.cacheDir, "drawing.png")
            savePicture(strokes, file)
            // It has a new id, as files are never changed once they are stored: OneDrive and undoing rely on that.
            store.adopt(file, context.getString(R.string.drawing) + ".png", "image/png", mapOf("type" to JsonPrimitive("image"), "drawing" to JsonPrimitive(true)))
        }
        val at = attachments.indexOfFirst { it.id == old?.id }
        attachments = if (at < 0) attachments + new else attachments.toMutableList().also { it[at] = new }
        if (old != null && at >= 0) removed += old
        if (doc.lines.any { it.attachment != null && it.attachment == old?.id }) body.edit { d, a, b -> Edited(d.copy(lines = d.lines.map { if (it.attachment == old?.id) it.copy(attachment = new.id) else it }), a, b) }
        else if (at < 0) body.edit { d, _, end -> d.insertPictures(listOf(new.id), end) }
        changes++
        save()
        return new
    }

    /** Asks for the menu of a picture or file. */
    var onHold: (Attachment) -> Unit = {}
    private fun hold(att: Attachment) { if (!readOnly) onHold(att) }

    /** Taken out of the note while it is open. Undoing brings a picture back into the text, and it is there again. */
    private val removed = ArrayList<Attachment>()

    fun remove(att: Attachment) {
        if (player.id == att.id) player.stop()
        removed += att
        attachments = attachments.filter { it.id != att.id }
        val line = doc.lines.indexOfFirst { it.attachment == att.id }
        if (line >= 0) body.change { d, _, _ -> d.withoutPicture(att.id) }
        changes++
    }

    private fun bringBack() {
        if (removed.isEmpty()) return
        val placed = doc.lines.mapNotNull { it.attachment }
        val back = removed.filter { it.id in placed }
        if (back.isNotEmpty()) { removed -= back.toSet(); attachments = attachments + back.map { it.placed(null) } } // it may be gone from OneDrive
    }

    fun close() { player.pause(); save(); store.deleteFiles(removed) }

    internal fun picture(id: String): Bitmap? {
        cache[id]?.let { return it }
        val att = attachments.find { it.id == id } ?: return null
        if (loading.add(id)) scope.launch { // otherwise it is being read, or not readable
            val file = store.fileOf(att)
            val (whole, bitmap) = withContext(Dispatchers.IO) {
                if (file.exists()) store.used(att)
                file.exists() to readPicture(store.shownFile(att), context.resources.displayMetrics.widthPixels)
            }
            if (bitmap != null) {
                if (whole) { cache.put(id, bitmap); small -= id; loading.remove(id) } else small[id] = bitmap
                body.pictureReady(id)
            }
            // Its coming is heard by `lookAgain`.
            val sync = (context.applicationContext as App).sync
            if (!whole && store.isFreed(att) && sync.has(att)) sync.bring(att) {}
        }
        return small[id]
    }

    /** An empty file for the camera app to write a picture to. */
    fun fileForCamera(): File {
        storeEmpty()
        val dir = File(context.cacheDir, "camera").apply { deleteRecursively(); mkdirs() }
        return File(dir, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT)) + ".jpg")
    }

    /** A note that is still empty is only in memory, and the phone may close the app while its camera is open or while it records. */
    fun storeEmpty() { app.current(id)?.takeIf { store.note(id) == null }?.let { store.save(it) } }

    /** The paper that was scanned, as a PDF. */
    fun attachScan(uri: Uri) = scope.launch {
        val at = LocalDate.now().toString()
        val file = File(context.cacheDir, "scan.pdf")
        val att = withContext(Dispatchers.IO) { runCatching {
            context.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
            store.adopt(file, context.getString(R.string.scan_name, at) + ".pdf", "application/pdf")
        }.getOrNull() }
        if (att == null) context.toast(R.string.scan_failed) else add(att)
    }

    fun attachFromCamera(file: File) = attach(listOf(context.uriFor(file))) { file.delete() }

    fun attach(uris: List<Uri>, copied: () -> Unit = {}) {
        if (uris.isEmpty()) return
        scope.launch {
            val added = withContext(Dispatchers.IO) { uris.map { uri -> runCatching { store.add(context.contentResolver, uri) }.getOrNull() }.also { copied() } }
            if (added.any { it == null }) context.toast(R.string.attach_failed)
            val good = added.filterNotNull()
            if (good.isEmpty()) return@launch
            attachments = attachments + good
            changes++
            val pictures = good.filter { it.isPicture }.map { it.id }
            if (pictures.isNotEmpty()) body.edit { d, _, end -> d.insertPictures(pictures, end) }
        }
    }

    private var sharing: Job? = null
    fun share() {
        if (sharing?.isActive == true) return
        keyboard(false)
        sharing = scope.launch { context.sharePdf(app, title.text.toString(), doc, attachments) }
    }

    fun keyboard(show: Boolean) {
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        if (show) keyboard.showSoftInput(if (title.hasFocus()) title else if (cell != null) cells.field else body, 0) else keyboard.hideSoftInputFromWindow(view.windowToken, 0)
    }

    /** The last line can be scrolled out from under the button that brings the tools back. */
    fun makeRoomBelow(more: Boolean) = view.getChildAt(0).run { setPadding(paddingLeft, paddingTop, paddingRight, ((if (more) 80 else 24) * density).toInt()) }

    fun rest() { keyboard(false); (view.getChildAt(0)).requestFocus() }

    /** Starts writing in a new note. */
    fun start() = view.post {
        title.requestFocus()
        keyboard(true)
    }

    /** Pictures that were not here may be now. */
    fun lookAgain() {
        for (att in attachments) if (att.isPicture && cache[att.id] == null && loading.remove(att.id)) body.pictureReady(att.id)
    }

    private val arrival = store.arrivals[id]

    fun save() {
        // Once the note was replaced from OneDrive, what is here is of the one before it, and was stored before that.
        if (changes == saved || store.arrivals[id] != arrival) return
        saved = changes
        val before = app.current(id) ?: return
        // Where a file is in OneDrive becomes known while the note is open.
        attachments = attachments.map { a -> before.attachments.find { it.id == a.id } ?: a }
        var after = before.copy(title = title.text.toString(), attachments = attachments)
        var edited = after != before
        if (bodyChanged) {
            val written = doc.write()
            after = after.copy(body = written.html, text = written.text)
            // Folding a section is kept, but is not an edit of the note.
            edited = edited || unfolded(written.html) != unfolded(stored.write().html)
            stored = doc
            bodyChanged = false
        }
        if (after != before) app.keep(after, touch = edited)
    }
    private fun unfolded(html: String) = html.replace(Regex("(<details[^>]*) open=\"\""), "$1")
    private var saved = 0

    companion object { internal val cache = object : LruCache<String, Bitmap>(64 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 } }
}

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
    var move by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf(false) }
    /** The tools above the keyboard are away until they are asked for in a note, as they take from the page. */
    var toolsAway by rememberSaveable { mutableStateOf(true) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var labels by remember { mutableStateOf(false) }
    SideEffect { open.onLabels = { panel = Panel.NONE; open.save(); open.keyboard(false); labels = true } }
    var reminding by remember { mutableStateOf(false) }
    val reminderHelp = rememberReminderHelp(app)
    SideEffect { open.onReminder = { panel = Panel.NONE; open.save(); open.keyboard(false); reminding = true } }
    var versions by remember { mutableStateOf(false) }
    SideEffect { open.onVersions = { panel = Panel.NONE; open.save(); open.keyboard(false); versions = true } }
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
        onDispose { if (recorder.intoOpenNote === into) recorder.intoOpenNote = null }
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
    fun keepDrawing() {
        val strokes = sketch?.strokes ?: return
        storing = scope.launch { keeping.withLock { if (strokes !== kept) { drawn = now.putDrawing(drawn, strokes); kept = strokes } } }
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
    fun leave() {
        storing?.takeIf { it.isActive }?.let { job -> scope.launch { job.join(); leave() }; return } // a drawing that was just finished
        open.endRecording()
        open.save()
        open.keyboard(false)
        app.back(me)
        if (fresh) app.store.note(id)?.takeIf { it.isEmpty }?.let { app.store.deleteForever(listOf(it)) } ?: app.store.note(id)?.let { if (onlyLink(it) != null) (context.applicationContext as App).titles.want(id) }
    }
    fun toggle(to: Panel) {
        panel = if (panel == to) Panel.NONE else to
        open.keyboard(panel == Panel.NONE)
    }
    // Without the keyboard nothing is written, so the cursor goes with it. It may only be away for another keyboard to come.
    @OptIn(ExperimentalLayoutApi::class)
    val keyboard = WindowInsets.isImeVisible
    var hadKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(keyboard) {
        if (hadKeyboard && !keyboard && panel == Panel.NONE && !link) { delay(500); open.rest() }
        hadKeyboard = keyboard
    }
    BackHandler { if (panel != Panel.NONE) panel = Panel.NONE else leave() }

    val sketching = sketch
    if (sketching != null) DrawPage(sketching, app.prefs) { keepDrawing(); sketch = null }
    else Column(Modifier.fillMaxSize().background(c.note(note.color, page = true)).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val place = (behind as? Screen.Notes)?.place
            BackButton(place?.let { app.nameOf(it) } ?: (behind as? Screen.Editor)?.let { context.nameOfLinked(app.store, it.id, app.hidden) } ?: stringResource(when (behind) { Screen.Search -> R.string.search_results; Screen.Files -> R.string.attachment; Screen.Reminders -> R.string.reminders; else -> R.string.app_title }), Modifier.weight(1f), ::leave)
            if (note.trashed) {
                GlyphButton(R.drawable.ic_rotate_ccw, stringResource(R.string.restore)) { app.restore(listOf(note)); leave() }
                GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete_forever), tint = c.red) { forever = true }
            } else {
                GlyphButton(R.drawable.ic_folder_input, stringResource(R.string.move)) { open.save(); move = true }
                GlyphButton(if (note.pinned) R.drawable.ic_pin_filled else R.drawable.ic_pin, stringResource(if (note.pinned) R.string.unpin else R.string.pin)) {
                    open.save()
                    app.current(id)?.let { app.keep(it.copy(pinned = !it.pinned, archived = it.archived && it.pinned)) }
                }
                GlyphButton(R.drawable.ic_share, stringResource(R.string.share)) { open.share() }
                GlyphButton(R.drawable.ic_trash_2, stringResource(R.string.delete), tint = c.red) {
                    open.endRecording()
                    open.save()
                    app.store.note(id)?.takeIf { !it.isEmpty }?.let { app.trash(listOf(it)) }
                    leave()
                }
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
            if (toolsAway && !note.trashed && open.cell == null) GlyphButton(
                R.drawable.ic_type, stringResource(R.string.tools_back), Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(RoundedCornerShape(14.dp)).background(c.card).background(c.muted.copy(alpha = .2f)),
                tint = c.text, glyph = 22.dp,
            ) { toolsAway = false }
        }
        if (!note.trashed) {
            if (panel == Panel.FORMAT && open.cell == null) FormatPanel(open, { link = true }) { toggle(Panel.FORMAT) }
            if (panel == Panel.ATTACH && open.cell == null) AttachPanel(
                { panel = Panel.NONE; pictures.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                ::takePicture,
                { panel = Panel.NONE; open.storeEmpty(); scan() },
                { panel = Panel.NONE; files.launch(arrayOf("*/*")) },
                { panel = Panel.NONE; if (recorder.noteId == null) microphone.launch(Manifest.permission.RECORD_AUDIO) },
                { draw(null) },
                { panel = Panel.NONE; open.addTable() },
                { panel = Panel.NONE; picking = Picking(null) },
            )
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
                    Tool(R.drawable.ic_paperclip, R.string.attach, panel == Panel.ATTACH, c.accent) { toggle(Panel.ATTACH) }
                    Tool(R.drawable.ic_signature, R.string.draw) { draw(null) }
                    Tool(R.drawable.ic_list_checks, R.string.tasks, s.list == ListKind.TASKS) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.TASKS, a, b) } }
                    Tool(R.drawable.ic_bold, R.string.bold, Style.BOLD in s.styles) { body.start(); body.toggle(Style.BOLD) }
                    Tool(R.drawable.ic_italic, R.string.italic, Style.ITALIC in s.styles) { body.start(); body.toggle(Style.ITALIC) }
                    Tool(R.drawable.ic_heading, R.string.heading, s.heading > 0) { body.start(); body.change { d, a, b -> d.setHeading(if (s.heading > 0) 0 else 2, a, b) } }
                    Tool(R.drawable.ic_list, R.string.bullets, s.list == ListKind.BULLETS) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.BULLETS, a, b) } }
                    Tool(R.drawable.ic_type, R.string.format, panel == Panel.FORMAT) { body.start(); toggle(Panel.FORMAT) }
                    Tool(R.drawable.ic_chevron_down, R.string.tools_away, tint = c.muted) { if (panel != Panel.NONE) toggle(panel); toolsAway = true }
                }
            }
        }
    }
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

@Composable
private fun AttachPanel(onPicture: () -> Unit, onCamera: () -> Unit, onScan: () -> Unit, onFile: () -> Unit, onRecord: () -> Unit, onDraw: () -> Unit, onTable: () -> Unit, onNote: () -> Unit) {
    val c = LocalColors.current
    val all = listOf(
        Triple(R.drawable.ic_image, R.string.attach_picture, onPicture),
        Triple(R.drawable.ic_camera, R.string.attach_camera, onCamera),
        Triple(R.drawable.ic_scan_line, R.string.attach_scan, onScan),
        Triple(R.drawable.ic_file, R.string.attach_file, onFile),
        Triple(R.drawable.ic_mic, R.string.attach_record, onRecord),
        Triple(R.drawable.ic_signature, R.string.draw, onDraw),
        Triple(R.drawable.ic_table, R.string.table, onTable),
        Triple(R.drawable.ic_notebook_text, R.string.attach_note, onNote),
    )
    Column(Modifier.fillMaxWidth().background(c.page).padding(8.dp, 12.dp), Arrangement.spacedBy(4.dp)) {
        for (row in all.chunked(4)) Row(Modifier.fillMaxWidth()) {
            for ((icon, name, onClick) in row) Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(4.dp, 8.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).background(c.card, RoundedCornerShape(16.dp)), Alignment.Center) { Glyph(icon, null, c.accent) }
                Text(stringResource(name), color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** Over the keyboard while a cell of a table is written in. */
@Composable
private fun TableBar(open: OpenNote, onMore: () -> Unit) {
    val c = LocalColors.current
    val cells = open.cells
    val at = open.cell ?: return
    open.doc // the last cell is another one once rows or columns are added
    @Composable
    fun Key(icon: Int, name: Int, text: Boolean = false, tint: Color = c.accent, enabled: Boolean = true, onClick: () -> Unit) {
        val said = stringResource(name)
        Row(
            Modifier.height(48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(c.card).clickable(enabled, role = Role.Button, onClick = onClick).then(if (text) Modifier else Modifier.semantics { contentDescription = said }).padding(horizontal = if (text) 10.dp else 0.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) {
            Glyph(icon, null, if (enabled) tint else c.muted.copy(alpha = .4f), if (text) 18.dp else 24.dp)
            if (text) Text(said, color = c.text, fontSize = 16.sp, maxLines = 1)
        }
    }
    HorizontalDivider(color = c.line)
    Row(Modifier.fillMaxWidth().background(c.page).navigationBarsPadding().padding(10.dp, 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Key(backwards(), R.string.cell_before, tint = c.text, enabled = cells.canStep(-1)) { cells.step(-1) }
        Key(onwards(), R.string.cell_after, tint = c.text, enabled = cells.canStep(1)) { cells.step(1) }
        Key(R.drawable.ic_plus, R.string.a_row, true) { cells.addRow(at.row + 1) }
        Key(R.drawable.ic_plus, R.string.a_column, true) { cells.addColumn(at.column + 1) }
        Key(R.drawable.ic_ellipsis, R.string.table, onClick = onMore)
        Key(R.drawable.ic_chevron_down, R.string.table_leave, tint = c.muted) { open.keyboard(false); cells.close() }
    }
}

@Composable
private fun TableSheet(open: OpenNote, onClose: () -> Unit) {
    val c = LocalColors.current
    open.doc
    val at = open.cell
    val table = open.cells.table
    if (at == null || table == null) return LaunchedEffect(Unit) { onClose() }
    val cells = open.cells
    fun then(work: () -> Unit): () -> Unit = { work(); onClose() }
    Sheet(stringResource(R.string.the_table), onClose) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            CardColumn {
                MenuRow(R.drawable.ic_between_horizontal_start, stringResource(R.string.row_above), onClick = then { cells.addRow(at.row) })
                HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
                MenuRow(R.drawable.ic_between_vertical_start, stringResource(R.string.column_before), onClick = then { cells.addColumn(at.column) })
                HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
                Row(Modifier.fillMaxWidth().toggleable(table.header, role = Role.Switch) { cells.setHeader(it) }.heightIn(min = 52.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_panel_top, null, c.accent, 22.dp)
                    Text(stringResource(R.string.first_row_heads), Modifier.weight(1f), c.text, fontSize = 17.sp)
                    AppSwitch(table.header)
                }
            }
            CardColumn {
                // The last row or column goes with the table.
                if (table.rows.size > 1) { MenuRow(R.drawable.ic_rows_2, stringResource(R.string.row_delete), c.red, onClick = then { cells.removeRow() }); HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
                if (table.columns > 1) { MenuRow(R.drawable.ic_columns_2, stringResource(R.string.column_delete), c.red, onClick = then { cells.removeColumn() }); HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
                MenuRow(R.drawable.ic_trash_2, stringResource(R.string.table_delete), c.red, onClick = then { cells.removeTable() })
            }
        }
    }
}

@Composable
private fun FormatPanel(open: OpenNote, onLink: () -> Unit, onClose: () -> Unit) {
    val c = LocalColors.current
    val s = open.state
    val body = open.body
    fun mark(style: Style): () -> Unit = { body.toggle(style) }
    fun list(kind: ListKind): () -> Unit = { body.change { d, a, b -> d.toggleList(kind, a, b) } }
    fun align(to: String): () -> Unit = { body.change { d, a, b -> d.setAlign(to, a, b) } }
    Column(Modifier.fillMaxWidth().background(c.page).padding(16.dp, 4.dp, 16.dp, 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.format), Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            GlyphButton(R.drawable.ic_x, stringResource(R.string.close), tint = c.muted, onClick = onClose)
        }
        Pieces {
            for ((level, name) in listOf(1 to R.string.heading_large, 2 to R.string.heading_small, 0 to R.string.plain)) Piece(s.heading == level || level == 2 && s.heading > 2, { body.change { d, a, b -> d.setHeading(level, a, b) } }) {
                Text(stringResource(name), color = it, fontSize = 16.sp, fontWeight = if (level > 0) FontWeight.SemiBold else null, maxLines = 1)
            }
        }
        Pieces {
            Tool(R.drawable.ic_bold, R.string.bold, Style.BOLD in s.styles, onClick = mark(Style.BOLD))
            Tool(R.drawable.ic_italic, R.string.italic, Style.ITALIC in s.styles, onClick = mark(Style.ITALIC))
            Tool(R.drawable.ic_underline, R.string.underline, Style.UNDERLINE in s.styles, onClick = mark(Style.UNDERLINE))
            Tool(R.drawable.ic_strikethrough, R.string.strike, Style.STRIKE in s.styles, onClick = mark(Style.STRIKE))
            Tool(R.drawable.ic_highlighter, R.string.highlight, Style.HIGHLIGHT in s.styles, onClick = mark(Style.HIGHLIGHT))
        }
        Pieces {
            Tool(R.drawable.ic_list, R.string.bullets, s.list == ListKind.BULLETS, onClick = list(ListKind.BULLETS))
            Tool(R.drawable.ic_list_ordered, R.string.numbers, s.list == ListKind.NUMBERS, onClick = list(ListKind.NUMBERS))
            Tool(R.drawable.ic_list_checks, R.string.tasks, s.list == ListKind.TASKS, onClick = list(ListKind.TASKS))
            Tool(R.drawable.ic_list_collapse, R.string.section, s.section) { body.edit { d, a, b -> if (s.section) Edited(d.unsetSection(d.lineAt(a)), a, b) else d.addSection(a, b) } }
        }
        Pieces {
            Tool(R.drawable.ic_align_right, R.string.align_right, s.align == "right", onClick = align("right"))
            Tool(R.drawable.ic_align_center, R.string.align_center, s.align == "center", onClick = align("center"))
            Tool(R.drawable.ic_align_left, R.string.align_left, s.align == "left", onClick = align("left"))
            Tool(R.drawable.ic_quote, R.string.quote, s.quote) { body.change { d, a, b -> d.toggleQuote(a, b) } }
            Tool(R.drawable.ic_code, R.string.code, s.code) { body.change { d, a, b -> d.toggleCode(a, b) } }
            Tool(R.drawable.ic_link, R.string.link, s.link != null, onClick = onLink)
        }
        Pieces {
            Tool(R.drawable.ic_undo_2, R.string.undo, false, s.canUndo) { body.undo() }
            Tool(R.drawable.ic_redo_2, R.string.redo, false, s.canRedo) { body.redo() }
            Tool(R.drawable.ic_remove_formatting, R.string.clear_format, false) { body.change { d, a, b -> d.clearFormat(a, b) } }
        }
    }
}

@Composable
private fun Pieces(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(LocalColors.current.line), Arrangement.spacedBy(1.dp), content = content)

@Composable
private fun RowScope.Piece(on: Boolean, onClick: () -> Unit, enabled: Boolean = true, content: @Composable (Color) -> Unit) {
    val c = LocalColors.current
    Box(Modifier.weight(1f).fillMaxHeight().background(c.card).background(if (on) c.soft else Color.Transparent).selectable(on, enabled, Role.Button, onClick = onClick), Alignment.Center) {
        content(if (!enabled) c.muted.copy(alpha = .4f) else if (on) c.accent else c.text)
    }
}

@Composable
private fun RowScope.Tool(icon: Int, name: Int, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) =
    Piece(on, onClick, enabled) { Glyph(icon, stringResource(name), it, 22.dp) }

@Composable
private fun LinkMenu(open: OpenNote, link: Mark, readOnly: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = LocalColors.current
    val doc = open.doc
    val href = link.href!!
    // What the menu was opened for may have changed under it.
    val line = if (link.end <= doc.text.length) doc.lineAt(link.start) else return
    val bare = link in doc.bareLinks
    val divider = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
    Sheet(siteOf(href).ifEmpty { href }, onClose) {
        CardColumn {
            MenuRow(R.drawable.ic_globe, stringResource(R.string.link_open)) { onClose(); open.body.onOpenLink(href) }
            divider()
            MenuRow(R.drawable.ic_copy, stringResource(R.string.link_copy)) { onClose(); context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, href)) }
            divider()
            MenuRow(R.drawable.ic_share, stringResource(R.string.share)) { onClose(); open.shareLink(href) }
            if (readOnly) return@CardColumn
            divider()
            if (doc.loneLink(line) == link) {
                val card = doc.cardOf(line) == link
                MenuRow(if (card) R.drawable.ic_type else R.drawable.ic_image, stringResource(if (card) R.string.link_as_text else R.string.link_as_card)) { onClose(); open.body.change { d, _, _ -> d.showLinkAsText(line, card) } }
                divider()
            }
            MenuRow(R.drawable.ic_trash_2, stringResource(if (bare) R.string.link_delete else R.string.link_remove), c.red) { onClose(); open.body.edit { d, a, b -> d.withoutLink(link, a, b) } }
        }
    }
}

@Composable
private fun NoteLinkMenu(open: OpenNote, link: Mark, readOnly: Boolean, onClose: () -> Unit, onOpen: () -> Unit, onOther: () -> Unit) {
    val c = LocalColors.current
    val doc = open.doc
    val line = if (link.end <= doc.text.length) doc.lineAt(link.start) else return
    val divider = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
    Sheet(doc.text.substring(link.start, link.end), onClose) {
        CardColumn {
            MenuRow(R.drawable.ic_notebook_text, stringResource(R.string.note_open)) { onClose(); onOpen() }
            if (readOnly) return@CardColumn
            divider()
            MenuRow(R.drawable.ic_repeat, stringResource(R.string.link_other)) { onClose(); onOther() }
            divider()
            if (doc.loneLink(line) == link) {
                val card = doc.cardOf(line) == link
                MenuRow(if (card) R.drawable.ic_type else R.drawable.ic_image, stringResource(if (card) R.string.link_as_text else R.string.link_as_card)) { onClose(); open.body.change { d, _, _ -> d.showLinkAsText(line, card) } }
                divider()
            }
            MenuRow(R.drawable.ic_unlink, stringResource(R.string.note_unlink), c.red) { onClose(); open.body.edit { d, a, b -> d.withoutLink(link, a, b) } }
        }
    }
}

@Composable
private fun LinkSheet(now: String?, onClose: () -> Unit, onSet: (String?) -> Unit) {
    val c = LocalColors.current
    var address by remember { mutableStateOf(now ?: "") }
    fun save() = if (address.isBlank()) onClose() else onSet(address.trim())
    Sheet(null, onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.link_address)) }, singleLine = true,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { save() },
            )
            Button(::save, Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.save), fontSize = 16.sp) }
            if (now != null) TextButton({ onSet(null) }, Modifier.fillMaxWidth().height(48.dp)) { Text(stringResource(R.string.link_remove), fontSize = 16.sp) }
        }
    }
}
