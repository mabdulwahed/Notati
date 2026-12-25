package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import io.github.mabdulwahed.notati.text.*
import kotlinx.coroutines.delay
import java.awt.Desktop
import java.awt.FileDialog
import java.io.File
import java.net.URI

/** The note that is open. */
class Open(val trial: Trial, val clip: Clip) {
    var title by mutableStateOf(TextFieldValue())
    val editing = Editing()
    /** Goes up when a picture was added, so that the page looks for it. */
    var pictures by mutableIntStateOf(0)
        private set

    init {
        val (name, doc) = trial.read() ?: (Trial.TITLE to Trial.sample())
        title = TextFieldValue(name); editing.load(doc)
    }

    fun startAgain() { title = TextFieldValue(Trial.TITLE); editing.load(Trial.sample()) }
    fun save() = trial.write(title.text, editing.doc)

    fun addPictures(all: List<ByteArray>) {
        if (all.isEmpty()) return
        val ids = all.map(trial::addPicture)
        pictures++
        editing.edit { d, a, b -> (if (a < b) d.replace(a, b, "") else Edited(d, a)).let { it.doc.insertPictures(ids, it.start) } }
    }

    fun copy() {
        if (editing.start == editing.end) return
        val written = editing.doc.piece(editing.start, editing.end).write()
        clip.put(written.text, written.html)
    }

    /** With its styles if it has any. Words without styles come as they were typed, with the spaces that HTML leaves out. */
    fun paste(plain: Boolean) {
        val text = clip.text()
        val styled = if (plain) null else clip.html()?.let { runCatching { readPasted(it, trial::has) }.getOrNull() }?.takeIf { it.text.isNotBlank() }
        when {
            styled != null && (!styled.isPlain || text == null) -> editing.insert(styled)
            !text.isNullOrEmpty() -> editing.type(text)
            !plain -> addPictures(clip.pictures())
        }
    }
}

private enum class Panel { HEADING, FORMAT, LINK, MORE }
private enum class Shade(val text: String, val icon: String) { DEVICE("حسب الجهاز", "monitor"), LIGHT("فاتح", "sun"), DARK("داكن", "moon") }

@Composable
fun NotePage(open: Open, pickPictures: () -> List<File>, startShade: Boolean? = null) {
    var shade by remember { mutableStateOf(when (startShade) { null -> Shade.DEVICE; true -> Shade.DARK; false -> Shade.LIGHT }) }
    val dark = when (shade) { Shade.DEVICE -> isSystemInDarkTheme(); Shade.LIGHT -> false; Shade.DARK -> true }
    CompositionLocalProvider(LocalColors provides if (dark) Dark else Light, LocalLayoutDirection provides LayoutDirection.Rtl) {
        val c = LocalColors.current
        val editing = open.editing
        val focus = remember { FocusRequester() }
        val titleFocus = remember { FocusRequester() }
        var panel by remember { mutableStateOf<Panel?>(null) }
        var menu by remember { mutableStateOf<Pair<IntOffset, Mark?>?>(null) }
        fun addPicture() { panel = null; open.addPictures(pickPictures().mapNotNull(::pictureIn)); focus.requestFocus() }
        fun browse(url: String) { if (noteIdOf(url) == null) runCatching { Desktop.getDesktop().browse(URI(url)) } }

        LaunchedEffect(open) { snapshotFlow { open.title.text to editing.doc }.collect { delay(400); runCatching { open.save() } } }

        Column(Modifier.fillMaxSize().background(c.card)) {
            Toolbar(editing, panel, { panel = if (panel == it) null else it }, ::addPicture, shade, { shade = it; panel = null }) { panel = null; open.startAgain(); focus.requestFocus() }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val scroll = rememberScrollState()
                val viewport = constraints.maxHeight
                val room = constraints.maxWidth
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = with(LocalDensity.current) { marginOf(room, this).toDp() })) {
                        val words = remember(editing.doc) { editing.doc.words.replace(ATOM, ' ') }
                        Row(Modifier.padding(top = 18.dp)) {
                            Words("ملاحظة تجريبية على هذا الحاسوب فقط", Modifier.weight(1f), c.muted, 14)
                            Words("الكلمات: ${words.split(Regex("\\s+")).count { it.isNotEmpty() }} • الأحرف: ${words.count { !it.isWhitespace() }}", color = c.muted, size = 14)
                        }
                        BasicTextField(
                            open.title, { open.title = it.copy(it.text.replace("\n", "")) },
                            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp).focusRequester(titleFocus).onPreviewKeyEvent {
                                if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter || it.key == Key.DirectionDown)) { if (it.key != Key.DirectionDown) editing.select(0); focus.requestFocus(); true } else false
                            },
                            textStyle = TextStyle(c.text, 24.sp, FontWeight.Bold, fontFamily = latinFont, lineHeight = 38.sp, textDirection = TextDirection.ContentOrRtl),
                            cursorBrush = SolidColor(c.accent),
                            visualTransformation = { TransformedText(paired(it.text), OffsetMapping.Identity) },
                            decorationBox = { field -> Box { if (open.title.text.isEmpty()) Words("العنوان", color = c.muted, size = 24, weight = FontWeight.Bold); field() } },
                        )
                    }
                    val pictureOf = remember(open.pictures) { { id: String -> open.trial.pictureOf(id) } }
                    NoteBody(editing, focus, scroll, viewport, BodyActions(
                        pictureOf, open::paste, open::copy, { panel = Panel.LINK }, ::browse, { at, link -> menu = at to link; panel = null },
                        { open.title = open.title.copy(selection = TextRange(open.title.text.length)); titleFocus.requestFocus() },
                    ), Modifier.fillMaxWidth())
                }
                CompositionLocalProvider(LocalScrollbarStyle provides ScrollbarStyle(48.dp, 8.dp, RoundedCornerShape(4.dp), 200, c.muted.copy(alpha = .25f), c.muted.copy(alpha = .5f))) {
                    VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(3.dp))
                }
            }
        }
        menu?.let { (at, link) -> TextMenu(open, at, link, { menu = null }, ::browse) { panel = Panel.LINK } }
        if (panel == Panel.LINK) LinkPanel(editing) { panel = null; focus.requestFocus() }
    }
}

@Composable
private fun Toolbar(editing: Editing, panel: Panel?, show: (Panel) -> Unit, onPicture: () -> Unit, shade: Shade, onShade: (Shade) -> Unit, onStartAgain: () -> Unit) {
    val c = LocalColors.current
    val s = editing.state
    fun list(kind: ListKind) = editing.change { d, a, b -> d.toggleList(kind, a, b) }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Tool("image", "إضافة صورة", tint = c.accent, onClick = onPicture)
        Tool("list_checks", "مهام", s.list == ListKind.TASKS) { list(ListKind.TASKS) }
        Box(Modifier.padding(horizontal = 6.dp).size(1.dp, 24.dp).background(c.line))
        Box {
            Tool("heading", "عنوان", s.heading > 0 || panel == Panel.HEADING) { show(Panel.HEADING) }
            if (panel == Panel.HEADING) Below({ show(Panel.HEADING) }) { Card(Modifier.width(190.dp)) {
                for ((level, name) in listOf(1 to "عنوان كبير", 2 to "عنوان صغير", 0 to "نص عادي")) MenuRow(null, name, on = s.heading == level || level == 2 && s.heading > 2, weight = if (level > 0) FontWeight.SemiBold else FontWeight.Normal) {
                    editing.change { d, a, b -> d.setHeading(level, a, b) }; show(Panel.HEADING)
                }
            } }
        }
        Tool("bold", "غامق (Ctrl+B)", Style.BOLD in s.styles) { editing.toggle(Style.BOLD) }
        Tool("italic", "مائل (Ctrl+I)", Style.ITALIC in s.styles) { editing.toggle(Style.ITALIC) }
        Tool("underline", "تحته خط (Ctrl+U)", Style.UNDERLINE in s.styles) { editing.toggle(Style.UNDERLINE) }
        Tool("highlighter", "تظليل", Style.HIGHLIGHT in s.styles) { editing.toggle(Style.HIGHLIGHT) }
        Tool("list", "قائمة نقطية", s.list == ListKind.BULLETS) { list(ListKind.BULLETS) }
        Tool("link", "رابط (Ctrl+K)", s.link != null) { show(Panel.LINK) }
        Box {
            Tool("type", "تنسيقات أخرى", panel == Panel.FORMAT) { show(Panel.FORMAT) }
            if (panel == Panel.FORMAT) Below({ show(Panel.FORMAT) }) { Card {
                Row {
                    Tool("strikethrough", "يتوسطه خط", Style.STRIKE in s.styles) { editing.toggle(Style.STRIKE) }
                    Tool("list_ordered", "قائمة مرقمة", s.list == ListKind.NUMBERS) { list(ListKind.NUMBERS) }
                    Tool("list_collapse", "قسم يُطوى", s.section) { editing.edit { d, a, b -> if (s.section) Edited(d.unsetSection(d.lineAt(a)), a, b) else d.addSection(a, b) } }
                    Tool("quote", "اقتباس", s.quote) { editing.change { d, a, b -> d.toggleQuote(a, b) } }
                    Tool("code", "كود", s.code) { editing.change { d, a, b -> d.toggleCode(a, b) } }
                }
                Row {
                    for ((to, name) in listOf("right" to "محاذاة لليمين", "center" to "توسيط", "left" to "محاذاة لليسار")) Tool("align_$to", name, s.align == to) { editing.change { d, a, b -> d.setAlign(to, a, b) } }
                    Tool("remove_formatting", "إزالة التنسيق") { editing.change { d, a, b -> d.clearFormat(a, b) } }
                }
            } }
        }
        Spacer(Modifier.weight(1f))
        Tool("undo_2", "تراجع (Ctrl+Z)", enabled = s.canUndo) { editing.undo() }
        Tool("redo_2", "إعادة (Ctrl+Y)", enabled = s.canRedo) { editing.redo() }
        Box {
            Tool("circle_ellipsis", "المزيد", panel == Panel.MORE, tint = c.accent) { show(Panel.MORE) }
            if (panel == Panel.MORE) Below({ show(Panel.MORE) }) { Card(Modifier.width(260.dp)) {
                for (one in Shade.entries) MenuRow(one.icon, one.text, on = one == shade) { onShade(one) }
                Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(c.line))
                MenuRow("history", "إعادة الملاحظة كما كانت", onClick = onStartAgain)
            } }
        }
    }
}

/** Under a button. The keys stay with the text. */
@Composable
private fun Below(onClose: () -> Unit, content: @Composable () -> Unit) {
    val place = remember { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            IntOffset((anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)), anchorBounds.bottom)
    } }
    Popup(place, onClose, PopupProperties(focusable = false), content = content)
}

@Composable
private fun TextMenu(open: Open, at: IntOffset, link: Mark?, onClose: () -> Unit, browse: (String) -> Unit, onLink: () -> Unit) {
    val place = remember(at) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            IntOffset((at.x - popupContentSize.width).let { if (it < 0) minOf(at.x, windowSize.width - popupContentSize.width) else it }, at.y.coerceAtMost(maxOf(0, windowSize.height - popupContentSize.height)))
    } }
    val editing = open.editing
    val some = editing.start != editing.end
    fun then(work: () -> Unit): () -> Unit = { onClose(); work() }
    Popup(place, onClose, PopupProperties(focusable = false)) { Card(Modifier.width(280.dp)) {
        if (link != null) {
            MenuRow("globe", "فتح الرابط", onClick = then { browse(link.href!!) })
            MenuRow("link", "تعديل الرابط", "Ctrl+K", onClick = then { editing.select(link.start, link.end); onLink() })
        }
        MenuRow("scissors", "قص", "Ctrl+X", enabled = some, onClick = then { open.copy(); editing.backspace() })
        MenuRow("copy", "نسخ", "Ctrl+C", enabled = some, onClick = then(open::copy))
        MenuRow("clipboard_paste", "لصق", "Ctrl+V", onClick = then { open.paste(false) })
        MenuRow("file_text", "لصق النص فقط", "Ctrl+Shift+V", onClick = then { open.paste(true) })
        MenuRow("text_select", "تحديد الكل", "Ctrl+A", onClick = then(editing::selectAll))
    } }
}

@Composable
private fun LinkPanel(editing: Editing, onClose: () -> Unit) {
    val c = LocalColors.current
    val here = remember { editing.state.link }
    var typed by remember { mutableStateOf(TextFieldValue(here.orEmpty(), TextRange(0, here.orEmpty().length))) }
    val focus = remember { FocusRequester() }
    fun done(address: String) { if (address != here.orEmpty()) editing.link(address); onClose() }
    Popup(Alignment.TopCenter, with(LocalDensity.current) { IntOffset(0, 60.dp.roundToPx()) }, onClose, PopupProperties(focusable = true)) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        Card(Modifier.width(420.dp)) {
            Row(Modifier.padding(6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp)).background(c.code).padding(horizontal = 12.dp), Alignment.CenterStart) {
                    if (typed.text.isEmpty()) Words("عنوان الرابط", color = c.muted)
                    BasicTextField(typed, { typed = it }, Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) false else when (e.key) { Key.Enter, Key.NumPadEnter -> { done(typed.text); true }; Key.Escape -> { onClose(); true }; else -> false }
                    }, textStyle = TextStyle(c.text, 15.sp, fontFamily = latinFont, textDirection = TextDirection.Ltr), singleLine = true, cursorBrush = SolidColor(c.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                }
                Box(Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(c.fill).press("حفظ") { done(typed.text) }.padding(horizontal = 16.dp), Alignment.Center) { Words("حفظ", color = c.onFill, weight = FontWeight.SemiBold) }
                if (here != null) Tool("trash_2", "إزالة الرابط") { done("") }
            }
        }
    }
}

/** Windows' own window for choosing files. */
private fun choosePictures(window: java.awt.Frame): List<File> = FileDialog(window, "إضافة صورة", FileDialog.LOAD).run {
    isMultipleMode = true
    file = "*.png;*.jpg;*.jpeg;*.webp;*.gif;*.bmp"
    isVisible = true
    files.toList()
}

fun main() {
    val open = Open(Trial(Trial.folder()), SystemClip)
    // Whole on a small screen too, above the taskbar.
    val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val size = DpSize(minOf(1080, screen.width).dp, minOf(800, screen.height).dp)
    application(exitProcessOnExit = true) {
        val picture = remember { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Open::class.java.getResourceAsStream("/notati.png")!!.use { it.readBytes() }).toComposeImageBitmap()) }
        Window({ runCatching { open.save() }; exitApplication() }, rememberWindowState(size = size, position = WindowPosition((screen.x + (screen.width - size.width.value) / 2).dp, (screen.y + (screen.height - size.height.value) / 2).dp)), title = "نوتاتي", icon = picture) {
            window.minimumSize = java.awt.Dimension(620, 420)
            NotePage(open, { choosePictures(window) })
        }
    }
}
