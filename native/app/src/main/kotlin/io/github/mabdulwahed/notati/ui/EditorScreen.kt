package io.github.mabdulwahed.notati.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import io.github.mabdulwahed.notati.Attachment
import io.github.mabdulwahed.notati.Note
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.Store
import io.github.mabdulwahed.notati.editor.EditorState
import io.github.mabdulwahed.notati.editor.NoteEditText
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

private enum class Panel { NONE, ATTACH, FORMAT }

/** An open note: its fields, and the views its text is written in. */
@SuppressLint("ViewConstructor", "SetTextI18n")
class OpenNote(private val context: Context, val store: Store, note: Note, private val colors: Colors, private val scope: CoroutineScope) {
    var note by mutableStateOf(note)
        private set
    var attachments by mutableStateOf(note.attachments)
        private set
    var state by mutableStateOf(EditorState())
        private set
    var doc by mutableStateOf(Doc())
        private set
    var writing by mutableStateOf(false)
        private set
    var pinned by mutableStateOf(note.pinned)
        private set
    /** Counts the changes, so that waiting to save starts again with each. */
    var changes by mutableIntStateOf(0)
        private set
    private var bodyChanged = false
    private val density = context.resources.displayMetrics.density
    private val loading = HashSet<String>()

    val title = EditText(context)
    val body = NoteEditText(context, colors.editor)
    val view = ScrollView(context)

    init {
        fun dp(n: Int) = (n * density).toInt()
        title.apply {
            background = null
            setPadding(0, 0, 0, dp(6))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(colors.editor.text); setHintTextColor(colors.editor.faint)
            hint = context.getString(R.string.title)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            setHorizontallyScrolling(false); maxLines = 6
            imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG_RTL
            gravity = Gravity.START
            setText(note.title)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) { body.startRtl = rtlOf(s); changes++ }
            })
            setOnEditorActionListener { _, _, _ -> body.requestFocus(); body.setSelection(0); true }
        }
        body.apply {
            startRtl = rtlOf(note.title)
            pictureOf = ::picture
            onEdit = { this@OpenNote.doc = it; bodyChanged = true; changes++ }
            onState = { this@OpenNote.state = it }
            onOpenLink = { open(Intent(Intent.ACTION_VIEW, Uri.parse(toUrl(it)))) }
            onOpenPicture = { id -> attachments.find { it.id == id }?.let(::open) }
            load(parseHtml(note.body, ::inText))
            emptyHint = context.getString(R.string.write_here)
        }
        doc = body.doc
        val focus = View.OnFocusChangeListener { _, _ -> writing = title.hasFocus() || body.hasFocus() }
        title.onFocusChangeListener = focus; body.onFocusChangeListener = focus
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(18), dp(12), dp(18), dp(24))
            // Focus rests here, so opening a note does not bring up the keyboard.
            isFocusableInTouchMode = true
            // A tap on the empty part of the page writes at the end.
            setOnClickListener { body.requestFocus(); body.setSelection(body.doc.text.length); keyboard(true) }
            addView(ComposeView(context).apply { setContent { NotatiTheme { Meta() } } }, MATCH_PARENT, WRAP_CONTENT)
            addView(title, MATCH_PARENT, WRAP_CONTENT)
            addView(body, MATCH_PARENT, WRAP_CONTENT)
            addView(ComposeView(context).apply { setContent { NotatiTheme { Files() } } }, MATCH_PARENT, WRAP_CONTENT)
        }
        view.apply { isFillViewport = true; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(column, MATCH_PARENT, WRAP_CONTENT) }
    }

    private fun rtlOf(s: CharSequence) = s.firstNotNullOfOrNull { io.github.mabdulwahed.notati.editor.isRtl(it) } ?: true
    private fun inText(id: String) = attachments.any { it.id == id && it.isPicture }

    @Composable
    private fun Meta() {
        val c = LocalColors.current
        val words = remember(doc) { doc.text.replace(ATOM, ' ').split(Regex("\\s+")).count { it.isNotEmpty() } }
        val letters = remember(doc) { doc.text.count { it != '\n' && it != ATOM } }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceBetween) {
            Text(stringResource(R.string.last_edit, dateText(LocalContext.current, note.updatedAt, false)), color = c.muted, fontSize = 13.sp)
            Text(stringResource(R.string.counts, "$words", "$letters"), color = c.muted, fontSize = 13.sp)
        }
    }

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
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp)).clickable { open(att) }.padding(12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).background(c.soft, RoundedCornerShape(10.dp)), Alignment.Center) {
                    Glyph(when { att.isPicture -> R.drawable.ic_image; att.type == "video" -> R.drawable.ic_film; att.mime.startsWith("audio/") -> R.drawable.ic_music; att.mime == "application/pdf" -> R.drawable.ic_file_text; else -> R.drawable.ic_file }, null, c.accent)
                }
                Column(Modifier.weight(1f)) {
                    Text(att.name, color = c.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(sizeText(LocalContext.current, att.size), color = c.muted, fontSize = 13.sp)
                }
            }
        }
    }

    private fun picture(id: String): Bitmap? {
        cache[id]?.let { return it }
        val att = attachments.find { it.id == id } ?: return null
        if (!loading.add(id)) return null // being read, or not readable
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { readPicture(store.fileOf(att), context.resources.displayMetrics.widthPixels) } ?: return@launch
            cache.put(id, bitmap)
            loading.remove(id)
            body.pictureReady(id)
        }
        return null
    }

    private fun open(att: Attachment) {
        val file = store.fileOf(att)
        if (!file.exists()) return say(R.string.file_missing)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, att.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun open(intent: Intent) = try { context.startActivity(intent) } catch (e: ActivityNotFoundException) { say(R.string.no_app) }
    private fun say(text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun attach(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val added = withContext(Dispatchers.IO) { uris.map { uri -> runCatching { store.add(context.contentResolver, uri) }.getOrNull() } }
            if (added.any { it == null }) say(R.string.attach_failed)
            val good = added.filterNotNull()
            if (good.isEmpty()) return@launch
            attachments = attachments + good
            changes++
            val pictures = good.filter { it.isPicture }.map { it.id }
            if (pictures.isNotEmpty()) body.edit { d, _, end -> d.insertPictures(pictures, end) }
        }
    }

    fun togglePin() { pinned = !pinned; changes++ }

    fun share() {
        val text = listOf(title.text.toString(), doc.text.replace(ATOM.toString(), "")).filter { it.isNotBlank() }.joinToString("\n\n")
        open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    fun keyboard(show: Boolean) {
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        if (show) keyboard.showSoftInput(body, 0) else keyboard.hideSoftInputFromWindow(view.windowToken, 0)
    }

    fun rest() { keyboard(false); (view.getChildAt(0)).requestFocus() }

    fun save() {
        if (changes == saved) return
        saved = changes
        val before = note
        var after = before.with("title" to JsonPrimitive(title.text.toString()), "pinned" to JsonPrimitive(pinned), "attachments" to JsonArray(attachments.map { it.json }))
        if (bodyChanged) doc.write().let { after = after.with("body" to JsonPrimitive(it.html), "text" to JsonPrimitive(it.text)) }
        bodyChanged = false
        if (after.json == before.json) return
        // Pinning is not an edit of the note.
        val edited = after.with("pinned" to JsonPrimitive(before.pinned)).json != before.json
        note = if (edited) after.with("updatedAt" to JsonPrimitive(Instant.now().toString())) else after
        store.save(note)
    }
    private var saved = 0

    companion object { private val cache = object : LruCache<String, Bitmap>(64 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 } }
}

@Composable
fun EditorScreen(store: Store, note: Note, onBack: () -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val open = remember(note.id, c) { OpenNote(context, store, store.notes.find { it.id == note.id } ?: note, c, scope) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var link by remember { mutableStateOf(false) }
    val pictures = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { open.attach(it) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { open.attach(it) }

    LaunchedEffect(open, open.changes) { if (open.changes > 0) { delay(600); open.save() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { open.save() }
    DisposableEffect(open) { onDispose { open.save() } }
    fun leave() { open.save(); open.keyboard(false); onBack() }
    fun toggle(to: Panel) {
        panel = if (panel == to) Panel.NONE else to
        open.keyboard(panel == Panel.NONE)
    }
    BackHandler { if (panel != Panel.NONE) panel = Panel.NONE else leave() }

    Column(Modifier.fillMaxSize().background(c.card).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = ::leave).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_chevron_right, null, c.accent, 28.dp)
                Text(stringResource(R.string.notes), color = c.accent, fontSize = 17.sp)
            }
            Spacer(Modifier.weight(1f))
            GlyphButton(R.drawable.ic_pin, stringResource(if (open.pinned) R.string.unpin else R.string.pin), on = open.pinned) { open.togglePin() }
            GlyphButton(R.drawable.ic_share, stringResource(R.string.share)) { open.share() }
            if (open.writing) TextButton({ panel = Panel.NONE; open.rest() }) { Text(stringResource(R.string.done), color = c.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        }
        HorizontalDivider(color = c.line)
        Box(Modifier.weight(1f).clipToBounds()) {
            AndroidView({ open.view }, Modifier.fillMaxSize(), update = {
                @SuppressLint("ClickableViewAccessibility")
                val touch = View.OnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP) panel = Panel.NONE; false }
                open.title.setOnTouchListener(touch); open.body.setOnTouchListener(touch)
            })
        }
        if (panel == Panel.FORMAT) FormatPanel(open, { link = true }) { toggle(Panel.FORMAT) }
        if (panel == Panel.ATTACH) AttachPanel(
            { panel = Panel.NONE; pictures.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            { panel = Panel.NONE; files.launch(arrayOf("*/*")) },
        )
        HorizontalDivider(color = c.line)
        Row(Modifier.fillMaxWidth().background(c.page).navigationBarsPadding().padding(4.dp), Arrangement.SpaceAround) {
            val s = open.state
            val body = open.body
            GlyphButton(R.drawable.ic_paperclip, stringResource(R.string.attach), on = panel == Panel.ATTACH) { toggle(Panel.ATTACH) }
            GlyphButton(R.drawable.ic_list_checks, stringResource(R.string.tasks), on = s.list == ListKind.TASKS, tint = c.text) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.TASKS, a, b) } }
            GlyphButton(R.drawable.ic_bold, stringResource(R.string.bold), on = Style.BOLD in s.styles, tint = c.text) { body.start(); body.toggle(Style.BOLD) }
            GlyphButton(R.drawable.ic_italic, stringResource(R.string.italic), on = Style.ITALIC in s.styles, tint = c.text) { body.start(); body.toggle(Style.ITALIC) }
            GlyphButton(R.drawable.ic_heading, stringResource(R.string.heading), on = s.heading > 0, tint = c.text) { body.start(); body.change { d, a, b -> d.setHeading(if (s.heading > 0) 0 else 2, a, b) } }
            GlyphButton(R.drawable.ic_list, stringResource(R.string.bullets), on = s.list == ListKind.BULLETS, tint = c.text) { body.start(); body.change { d, a, b -> d.toggleList(ListKind.BULLETS, a, b) } }
            GlyphButton(R.drawable.ic_type, stringResource(R.string.format), on = panel == Panel.FORMAT, tint = c.text) { body.start(); toggle(Panel.FORMAT) }
        }
    }
    if (link) LinkSheet(open.state.link, { link = false }) { href ->
        link = false
        open.body.edit { d, a, b ->
            val old = d.linkAt(a)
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

@Composable
private fun AttachPanel(onPicture: () -> Unit, onFile: () -> Unit) {
    val c = LocalColors.current
    Column(Modifier.fillMaxWidth().background(c.page).padding(16.dp)) {
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(c.card)) {
            for ((i, row) in listOf(listOf(R.drawable.ic_image, R.string.attach_picture, R.string.picture_place), listOf(R.drawable.ic_file, R.string.attach_file, R.string.file_place)).withIndex()) {
                if (i == 1) HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line)
                Row(Modifier.fillMaxWidth().clickable(onClick = if (i == 0) onPicture else onFile).heightIn(min = 56.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Glyph(row[0], null, c.accent)
                    Text(stringResource(row[1]), Modifier.weight(1f), c.text, fontSize = 17.sp)
                    Text(stringResource(row[2]), color = c.muted, fontSize = 14.sp)
                }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkSheet(now: String?, onClose: () -> Unit, onSet: (String?) -> Unit) {
    val c = LocalColors.current
    var address by remember { mutableStateOf(now ?: "") }
    fun save() = if (address.isBlank()) onClose() else onSet(address.trim())
    ModalBottomSheet(onClose, containerColor = c.page) {
        Column(Modifier.padding(16.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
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
