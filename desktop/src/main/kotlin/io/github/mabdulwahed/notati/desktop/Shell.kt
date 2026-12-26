package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant

@Composable
fun isDark(prefs: Prefs) = prefs.dark ?: isSystemInDarkTheme()

/** The colours, words, fonts and sizes that were chosen, for all that is in the window. */
@Composable
fun Chosen(prefs: Prefs, content: @Composable () -> Unit) {
    val words = Tongue.of(prefs.english)
    val screen = LocalDensity.current
    val letters = Letters(prefs.text, words.rtl)
    val size = letters.look.size(words.rtl) / 100f
    CompositionLocalProvider(
        LocalColors provides if (isDark(prefs)) Dark else Light, LocalTongue provides words, LocalLetters provides letters,
        LocalLayoutDirection provides if (words.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, LocalDensity provides remember(screen, size) { Density(screen.density, screen.fontScale * size) }, content = content,
    )
}

/** Everything in the window: the folders, the notes and the one that is open. */
@Composable
fun Shell(desk: Desk, folder: File? = null, pickPictures: () -> List<File> = { emptyList() }, onOpenFolder: () -> Unit = {}) = Chosen(desk.prefs) {
    val c = LocalColors.current
    val store = desk.store
    LaunchedEffect(store.loaded) { if (store.loaded) { store.emptyTrash(Instant.now()); desk.start() } }
    LaunchedEffect(store.folders, store.labels) { if (store.loaded) desk.leaveMissing() }
    val open = desk.open
    LaunchedEffect(open) { if (open != null) snapshotFlow { open.title.text to open.editing.doc }.collect { delay(400); open.save() } }
    LaunchedEffect(desk.wanted, desk.sheet == null, desk.section) {
        if (desk.sheet != null || desk.section != null || !store.loaded) return@LaunchedEffect
        withFrameNanos { } // what it goes to is on the page by then
        val to = when (desk.zone) { Zone.LIST -> desk.listKeys; Zone.SEARCH -> desk.searchKeys; Zone.TITLE -> desk.titleKeys; Zone.TEXT -> desk.textKeys }
        if (runCatching { to.requestFocus() }.isFailure) runCatching { desk.listKeys.requestFocus() } // it has left the page
    }
    Box(Modifier.fillMaxSize().background(c.page)) {
        if (store.unopened) return@Box Unopened { store.load() }
        if (!store.loaded) return@Box
        Column {
            if (store.failed) Warning(t("save_failed")) { store.failed = false }
            if (store.unread) Warning(t("some_unread")) { store.unread = false }
            BoxWithConstraints(Modifier.weight(1f)) {
                // With larger letters they may take more, but not from a small window.
                val large = LocalLetters.current.let { it.look.size(it.rtl) / 100f }.coerceIn(1f, 1.4f)
                val side = (maxWidth * .19f * large).coerceIn(216.dp, maxOf(216.dp, minOf(272.dp * large, maxWidth * .24f)))
                val list = (maxWidth * .26f * large).coerceIn(280.dp, maxOf(280.dp, minOf(372.dp * large, maxWidth * .31f)))
                Row {
                    Sidebar(desk, side)
                    val grid = desk.grid && desk.search == null
                    if (desk.section != null) {
                        SettingsList(desk, minOf(list, 300.dp)); Edge()
                        SettingsPage(desk, Modifier.weight(1f), folder, onOpenFolder)
                    } else {
                        if (!grid || open == null) NoteList(desk, if (grid) Modifier.weight(1f) else Modifier.width(list), grid)
                        if (!grid) Edge()
                        if (open != null) key(open) { NotePage(desk, open, Modifier.weight(1f), pickPictures) }
                        else if (!grid) Box(Modifier.weight(1f).fillMaxHeight().background(c.card), Alignment.Center) { if (desk.listed.isNotEmpty()) Words(t("pick_note"), color = c.muted) }
                    }
                }
            }
        }
        desk.said?.let { Undo(it, Modifier.align(Alignment.BottomCenter)) { desk.undoSaid() } }
        desk.menu?.let { MenuPopup(it) { desk.menu = null } }
        desk.sheet?.let { key(it) { SheetOver(desk, it) } }
    }
}

@Composable
private fun Edge() = Box(Modifier.width(1.dp).fillMaxHeight().background(LocalColors.current.line))

@Composable
private fun Warning(text: String, onClose: () -> Unit) = Row(Modifier.fillMaxWidth().background(LocalColors.current.red.copy(alpha = .14f)).padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Words(text, Modifier.weight(1f), LocalColors.current.red, lines = 2)
    Tool("x", t("close"), onClick = onClose)
}

@Composable
private fun Undo(said: Said, modifier: Modifier, onUndo: () -> Unit) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(24.dp)
    Row(modifier.padding(20.dp).shadow(8.dp, shape).background(if (c.dark) androidx.compose.ui.graphics.Color(0xff2a2a2d) else c.card, shape).border(1.dp, c.line, shape).heightIn(min = 46.dp).padding(start = 18.dp, end = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (said.icon != null) Glyph(said.icon, c.muted, 18.dp)
        Words(said.text, Modifier.padding(end = 12.dp))
        if (said.undo != null) Button(t("undo"), icon = "undo_2", back = c.soft, front = c.accent, onClick = onUndo)
    }
}

/** The notes could not be opened, and nothing of them is changed. */
@Composable
private fun Unopened(onAgain: () -> Unit) = Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Words(t("open_failed"), size = 20, weight = FontWeight.Bold)
    Words(t("open_failed_what"), Modifier.widthIn(max = 460.dp), LocalColors.current.muted, lines = 5)
    Button(t("try_again"), onClick = onAgain)
}
