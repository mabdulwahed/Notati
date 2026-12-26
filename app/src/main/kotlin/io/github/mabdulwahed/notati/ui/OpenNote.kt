package io.github.mabdulwahed.notati.ui

import android.annotation.SuppressLint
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
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.add
import io.github.mabdulwahed.notati.data.Attachment
import io.github.mabdulwahed.notati.data.Link
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.Preview
import io.github.mabdulwahed.notati.data.linkOf
import io.github.mabdulwahed.notati.data.reminder
import io.github.mabdulwahed.notati.draw.*
import io.github.mabdulwahed.notati.editor.Cell
import io.github.mabdulwahed.notati.editor.CellEditor
import io.github.mabdulwahed.notati.text.EditorState
import io.github.mabdulwahed.notati.editor.LinkPreview
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.*
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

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
        // Asked a moment later, as what holds a field still says it has the focus while the field is losing it.
        val focus = View.OnFocusChangeListener { _, _ -> view.post { writing = title.hasFocus() || cells.hasFocus() } }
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

    private fun rtlOf(s: CharSequence) = s.firstNotNullOfOrNull { io.github.mabdulwahed.notati.text.isRtl(it) } ?: pageRtl
    private fun sizeTitle(s: CharSequence) = title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * (if (rtlOf(s)) look.arabic else look.english) / 100)
    private fun inText(id: String) = attachments.any { it.id == id && it.isPicture }

    /** Asks for what was written here before. */
    var onVersions: () -> Unit = {}

    @Composable
    private fun Meta() {
        val c = LocalColors.current
        val words = remember(doc) { doc.words.replace(ATOM, ' ').split(Regex("\\s+")).count { it.isNotEmpty() } }
        val letters = remember(doc) { doc.words.count { it != '\n' && it != '\t' && it != ATOM } }
        var showLetters by remember { mutableStateOf(false) }
        val date = dateText(LocalContext.current, app.current(id)?.updatedAt ?: "", false)
        val edited = stringResource(R.string.last_edit, date)
        // The count is always whole. The date is cut short where a large font leaves no room, so they stay on one line.
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(Modifier.weight(1f, fill = false).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.versions), role = Role.Button) { onVersions() }.semantics { contentDescription = edited }.heightIn(min = 48.dp).padding(end = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Glyph(R.drawable.ic_history, null, c.accent, 16.dp)
                Text(date, color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(if (showLetters) R.string.show_words else R.string.show_letters), role = Role.Button) { showLetters = !showLetters }.heightIn(min = 48.dp).padding(start = 8.dp), Alignment.CenterEnd) {
                Text(if (showLetters) pluralStringResource(R.plurals.letter_count, letters, "$letters") else pluralStringResource(R.plurals.word_count, words, "$words"), color = c.muted, fontSize = 13.sp, maxLines = 1)
            }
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
        val coming = incoming.isFor(id)
        if (files.isEmpty() && !coming) return
        Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(R.drawable.ic_paperclip, null, c.muted, 18.dp)
                Text(stringResource(R.string.files), color = c.muted, fontSize = 15.sp)
            }
            if (coming) Text(stringResource(R.string.file_adding), color = c.muted, fontSize = 15.sp)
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
        if (!recorder.start(id, context.getString(R.string.recording_name, at) + ".aac")) context.toast(R.string.record_failed)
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
        if (old != null && at >= 0) { removed += old; store.remember(old) }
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
        store.remember(att)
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
    fun attachScan(uri: Uri) {
        val name = context.getString(R.string.scan_name, LocalDate.now().toString()) + ".pdf"
        bring(R.string.scan_failed) {
            val file = File(context.cacheDir, "scan.pdf")
            context.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
            listOf(store.adopt(file, name, "application/pdf"))
        }
    }

    fun attachFromCamera(file: File) = context.uriFor(file).let { uri -> bring(R.string.attach_failed) { listOf(store.add(context.contentResolver, uri)).also { file.delete() } } }

    fun attach(uris: List<Uri>) {
        if (uris.isNotEmpty()) bring(R.string.attach_failed) { uris.map { uri -> runCatching { store.add(context.contentResolver, uri) }.getOrNull() } }
    }

    private val incoming = (context.applicationContext as App).incoming
    private var bringing = 0

    /** The files are copied even if this page is closed meanwhile, so the note has to be stored for them. */
    private fun bring(failed: Int, copy: () -> List<Attachment?>) {
        storeEmpty()
        bringing++
        incoming.bring(id, copy) { all -> bringing--; if (!all) context.toast(failed) }
    }

    /** Files that were copied into the app for this note. */
    fun take(files: List<Attachment>) {
        val pictures = files.filter { it.isPicture }.map { it.id }
        if (pictures.isEmpty()) return files.forEach(::add)
        attachments = attachments + files
        changes++
        // In a page that was made anew meanwhile, the cursor is not where it was.
        body.edit { d, _, end -> d.insertPictures(pictures, if (bringing > 0) end else d.text.length) }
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
