package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.awt.Cursor
import java.io.File
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** Writes what is typed a moment later, and brings the keys to where they are wanted. */
@Composable
private fun Follow(desk: Desk) {
    val open = desk.open
    LaunchedEffect(open) { if (open != null) snapshotFlow { open.title.text to open.editing.doc }.collect { delay(400); open.save() } }
    LaunchedEffect(open, desk.store.notes) { desk.follow() }
    LaunchedEffect(open, desk.store.notes, desk.hidden) { open?.nameLinks() }
    LaunchedEffect(desk.wanted, desk.sheet == null, desk.section, desk.lock.appOpen) {
        if (!desk.lock.appOpen || desk.sheet != null || desk.section != null || !desk.store.loaded) return@LaunchedEffect
        withFrameNanos { } // what it goes to is on the page by then
        val to = when (desk.zone) { Zone.LIST -> desk.listKeys; Zone.SEARCH -> desk.searchKeys; Zone.TITLE -> desk.titleKeys; Zone.TEXT -> desk.textKeys }
        if (runCatching { to.requestFocus() }.isFailure) runCatching { desk.listKeys.requestFocus() } // it has left the page
    }
}

/** What lies over the page. */
@Composable
private fun BoxScope.Over(desk: Desk) {
    desk.said?.let { Undo(it, Modifier.align(Alignment.BottomCenter)) { desk.undoSaid() } }
    desk.menu?.let { MenuPopup(it) { desk.menu = null } }
    desk.sheet?.let { key(it) { SheetOver(desk, it) } }
}

/** A window with a note alone. */
@Composable
fun NoteShell(desk: Desk) = Chosen(desk.prefs) {
    Follow(desk)
    Box(Modifier.fillMaxSize().background(LocalColors.current.card)) {
        if (!desk.lock.appOpen) return@Box LockPage(desk, null, t("app_locked"), Modifier.fillMaxWidth(), asks = false, desk::openApp)
        desk.open?.let { key(it) { NotePage(desk, it, Modifier.fillMaxSize()) } }
        Over(desk)
    }
}

/** Everything in the window: the folders, the notes and the one that is open. */
@Composable
fun Shell(desk: Desk, folder: File? = null, onOpenFolder: () -> Unit = {}) = Chosen(desk.prefs) {
    val c = LocalColors.current
    val store = desk.store
    LaunchedEffect(store.loaded) { if (store.loaded) { if (desk.sync?.signedIn != true) store.emptyTrash(Instant.now()); desk.start() } }
    LaunchedEffect(desk.sync?.leftBehind) { if ((desk.sync?.leftBehind ?: 0) > 0) desk.section = Part.ACCOUNT }
    LaunchedEffect(store.folders, store.labels) { if (store.loaded) desk.leaveMissing() }
    LaunchedEffect(store.loaded, store.folders) { if (store.loaded) desk.lock.handOver(store) }
    LaunchedEffect(store.loaded) { if (store.loaded) desk.titles.look() }
    LaunchedEffect(desk.hidden, store.notes) { if (store.loaded) desk.hideLocked() }
    LaunchedEffect(desk.lock.closings) { if (desk.lock.closings > 0) desk.closeOver() }
    val open = desk.open
    Follow(desk)
    Box(Modifier.fillMaxSize().background(c.page).doubled(desk)) {
        if (store.unopened) return@Box Unopened { store.load() }
        if (!store.loaded) return@Box
        if (!desk.lock.appOpen) {
            LockPage(desk, null, t("app_locked"), Modifier.fillMaxWidth(), onOpen = desk::openApp)
            desk.said?.takeIf { it.undo == null }?.let { Undo(it, Modifier.align(Alignment.BottomCenter)) {} }
            return@Box
        }
        Column {
            if (store.failed) Warning(t("save_failed")) { store.failed = false }
            if (store.unread) Warning(t("some_unread")) { store.unread = false }
            BoxWithConstraints(Modifier.weight(1f)) {
                // With larger letters they may take more, but not from a small window.
                val large = LocalLetters.current.let { it.look.size(it.rtl) / 100f }.coerceIn(1f, 1.4f)
                val (sideNow, onSide) = remember { mutableStateOf<Dp?>(null) } // while it is dragged
                val (listNow, onList) = remember { mutableStateOf<Dp?>(null) }
                val side = (sideNow ?: desk.prefs.sideWidth.takeIf { it > 0 }?.dp ?: (maxWidth * .19f * large).coerceIn(216.dp, maxOf(216.dp, minOf(272.dp * large, maxWidth * .24f)))).coerceIn(190.dp, maxOf(216.dp, maxWidth * .35f))
                val list = (listNow ?: desk.prefs.listWidth.takeIf { it > 0 }?.dp ?: (maxWidth * .26f * large).coerceIn(280.dp, maxOf(280.dp, minOf(372.dp * large, maxWidth * .31f)))).coerceIn(240.dp, maxOf(280.dp, maxWidth - side - 380.dp))
                val (besideNow, onBeside) = remember { mutableStateOf<Dp?>(null) }
                val rest = maxWidth - side
                val beside = (besideNow ?: desk.prefs.besideWidth.takeIf { it > 0 }?.dp ?: minOf(rest * .48f, 680.dp)).coerceIn(380.dp, maxOf(380.dp, rest - 292.dp))
                val grid = desk.grid && desk.search == null
                Row {
                    Sidebar(desk, side)
                    if (desk.section != null) {
                        SettingsList(desk, minOf(list, 300.dp)); Edge()
                        SettingsPage(desk, Modifier.weight(1f), folder, onOpenFolder)
                    } else if (desk.lockedPlace) key(desk.place) { LockPage(desk, desk.nameOf(desk.place), t("folder_locked"), Modifier.weight(1f)) { desk.whenOpen(true) { desk.go(desk.place) } } }
                    else {
                        NoteList(desk, if (grid) Modifier.weight(1f) else Modifier.width(list), grid)
                        if (!grid || open != null) Edge()
                        if (open != null) key(open) { NotePage(desk, open, if (grid) Modifier.width(beside) else Modifier.weight(1f)) }
                        else if (desk.away != null) Away(desk, Modifier.weight(1f))
                        else if (!grid) Box(Modifier.weight(1f).fillMaxHeight().background(c.card), Alignment.Center) { if (desk.listed.isNotEmpty()) Words(t("pick_note"), color = c.muted) }
                    }
                }
                Grip(t("resize_side"), side, 3.dp, onSide) { desk.prefs.sideWidth = it }
                if (desk.lockedPlace) Unit
                else if (desk.section == null && grid) { if (open != null) Grip(t("resize_list"), maxWidth - beside, 1.dp, { onBeside(it?.let { at -> maxWidth - at }) }) { desk.prefs.besideWidth = if (it == 0) 0 else maxWidth.value.roundToInt() - it } }
                else if (desk.section == null) Grip(t("resize_list"), side + list, 1.dp, { onList(it?.minus(side)) }) { desk.prefs.listWidth = if (it == 0) 0 else it - side.value.roundToInt() }
            }
        }
        Over(desk)
    }
}

/** The second click on a note gives it its own window. It is caught here, as the page can be another one by then. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.doubled(desk: Desk) = pointerInput(desk) {
    awaitPointerEventScope {
        var (time, at) = 0L to Offset.Zero
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            if (e.type != PointerEventType.Press) continue
            val now = e.changes.first()
            val id = desk.clicked?.takeIf { e.button != PointerButton.Secondary && now.uptimeMillis - time < 500 && (now.position - at).getDistance() < 8.dp.toPx() }
            desk.clicked = null; time = now.uptimeMillis; at = now.position
            if (id == null) continue
            now.consume()
            do { val up = awaitPointerEvent(PointerEventPass.Initial); up.changes.forEach { it.consume() } } while (up.changes.any { it.pressed })
            desk.pop(id)
        }
    }
}

/** The line at the end of a column, to change its width by. Two clicks give it back the width it had by itself. */
@Composable
private fun Grip(name: String, at: Dp, before: Dp, onMove: (Dp?) -> Unit, onDone: (Int) -> Unit) {
    val c = LocalColors.current
    val way = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val now by rememberUpdatedState(at)
    val (move, done) = rememberUpdatedState(onMove) to rememberUpdatedState(onDone)
    val mouse = remember { MutableInteractionSource() }
    val over by mouse.collectIsHoveredAsState()
    var held by remember { mutableStateOf(false) }
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        Modifier.offset(x = at - before).width(8.dp).fillMaxHeight().semantics { contentDescription = name }.hoverable(mouse).pointerHoverIcon(PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR))).onGloballyPositioned { placed[0] = it }.pointerInput(way) {
            var last = 0L
            awaitEachGesture {
                val down = awaitFirstDown().also { it.consume() }
                fun x(change: PointerInputChange) = placed[0]!!.localToRoot(change.position).x // it moves with the mouse
                val (from, width) = x(down) to now
                var to: Dp? = null
                held = true
                while (true) {
                    val change = awaitPointerEvent().changes.first().also { it.consume() }
                    if (to != null || abs(x(change) - from) > 2) to = (width + ((x(change) - from) * way).toDp()).also { move.value(it) }
                    if (!change.pressed) break
                }
                held = false
                if (to != null) done.value(now.value.roundToInt()) else if (down.uptimeMillis - last < 500) done.value(0)
                move.value(null); last = down.uptimeMillis
            }
        },
    ) { if (over || held) Box(Modifier.padding(start = before - 1.dp).width(3.dp).fillMaxHeight().background(c.fill)) }
}

/** In the place of a note that is open in its own window. */
@Composable
private fun Away(desk: Desk, modifier: Modifier) = Column(modifier.fillMaxHeight().background(LocalColors.current.card).padding(24.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    val c = LocalColors.current
    Glyph("app_window", c.muted, 34.dp)
    Words(t("in_window"), color = c.muted, lines = 3, align = TextAlign.Center)
    Button(t("show_window"), onClick = desk::popShown)
    Button(t("back_here"), back = c.field, front = c.text, onClick = desk::unpopShown)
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
        if (said.undo != null) Button(t(said.button.second), icon = said.button.first, back = c.soft, front = c.accent, onClick = onUndo)
    }
}

/** The notes could not be opened, and nothing of them is changed. */
@Composable
private fun Unopened(onAgain: () -> Unit) = Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Words(t("open_failed"), size = 20, weight = FontWeight.Bold)
    Words(t("open_failed_what"), Modifier.widthIn(max = 460.dp), LocalColors.current.muted, lines = 5)
    Button(t("try_again"), onClick = onAgain)
}
