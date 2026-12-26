package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import io.github.mabdulwahed.notati.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.SwingUtilities

/** Not in the program's own folder, %LOCALAPPDATA%\Notati, which is emptied when it is removed. */
private fun dataFolder() = File(System.getProperty("notati.folder") ?: System.getenv("LOCALAPPDATA")?.let { "$it\\Notati Data" } ?: (System.getProperty("user.home") + "/.notati"))

/** Windows' own window for choosing files. */
private fun choosePictures(window: Frame, title: String): List<File> = FileDialog(window, title, FileDialog.LOAD).run {
    isMultipleMode = true
    file = "*.png;*.jpg;*.jpeg;*.webp;*.gif;*.bmp"
    isVisible = true
    files.toList()
}

/** As the window was, if it still fits a screen, or in the middle and whole on a small one too, above the taskbar. */
private fun placeOf(kept: List<String>): WindowState {
    val screens = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
    val (x, y, w, h) = kept.take(4).mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 } ?: listOf(0, 0, 0, 0)
    val middle = java.awt.Rectangle(x + w / 4, y, maxOf(1, w / 2), 40) // the bar, to hold it by
    if (w > 0 && screens.screenDevices.any { it.defaultConfiguration.bounds.contains(middle) }) return WindowState(if ("max" in kept) WindowPlacement.Maximized else WindowPlacement.Floating, position = WindowPosition(x.dp, y.dp), size = DpSize(w.dp, h.dp))
    val screen = screens.maximumWindowBounds
    val (width, height) = minOf(1440, screen.width) to minOf(880, screen.height)
    return WindowState(position = WindowPosition((screen.x + (screen.width - width) / 2).dp, (screen.y + (screen.height - height) / 2).dp), size = DpSize(width.dp, height.dp))
}

private fun Frame.raise() { if (extendedState and Frame.ICONIFIED != 0) extendedState = extendedState and Frame.ICONIFIED.inv(); toFront(); requestFocus() }

/** A note in its own window, which opens as large as the last one was left. */
@Composable
private fun NoteWindow(desk: Desk, icon: Painter) {
    val prefs = desk.prefs
    val state = remember {
        val size = prefs.noteWindow.take(2).mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } ?: listOf(960, 720)
        WindowState(if (prefs.noteWindow.isEmpty() || "max" in prefs.noteWindow) WindowPlacement.Maximized else WindowPlacement.Floating, size = DpSize(size[0].dp, size[1].dp))
    }
    LaunchedEffect(Unit) { snapshotFlow { state.placement to state.size }.drop(1).collectLatest { (placement, size) ->
        delay(300)
        prefs.noteWindow = if (placement == WindowPlacement.Floating) listOf("${size.width.value.toInt()}", "${size.height.value.toInt()}") else (prefs.noteWindow - "max").ifEmpty { listOf("960", "720") } + "max"
    } }
    val title = desk.open?.title?.text.orEmpty().ifBlank { desk.words.say("untitled") }
    Window(desk::leaveWindow, state, title = title, icon = icon, onPreviewKeyEvent = desk::onKey) {
        val dark = isDark(prefs)
        LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(460, 360) }
        LaunchedEffect(desk.front) { if (desk.front > 0) window.raise() }
        LaunchedEffect(dark) { colorBar(window.windowHandle, dark, (if (dark) Dark else Light).side.toArgb()) }
        NoteShell(desk) { choosePictures(window, desk.words.say("add_picture")) }
    }
}

fun main() {
    val folder = dataFolder().apply { mkdirs() }
    val only = OnlyOne(folder)
    if (!only.first) return only.showOther()

    val prefs = Prefs(File(folder, "prefs.json"))
    val shelf = NotesFile(File(folder, "notes.db"))
    val store = Store(shelf, folder, prefs.deviceId) { SwingUtilities.invokeLater(it) }
    store.load { listOf(sampleNote(Tongue.of(prefs.english).say("sample_title"), prefs.deviceId)) }

    application(exitProcessOnExit = true) {
        val scope = rememberCoroutineScope()
        val desk = remember { Desk(store, prefs, SystemClip, scope) }
        val icon = remember { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Desk::class.java.getResourceAsStream("/notati.png")!!.use { it.readBytes() }).toComposeImageBitmap()) }
        val state = remember { placeOf(prefs.window) }
        var warned by remember { mutableStateOf(false) }

        fun leave() {
            desk.closeAll()
            val saved = runCatching { runBlocking { withTimeout(15_000) { store.secure() } } }.isSuccess
            if (!saved && !warned) { warned = true; store.failed = true; return } // the disk may be full: it is said once, and the next time it closes
            if (saved) runCatching { runBlocking { withTimeout(5_000) { store.write(report = false) { shelf.close() }.await() } } } // all of it is in the one file then
            val max = state.placement != WindowPlacement.Floating
            // One that fills the screen keeps the place it had before.
            val place = if (max && prefs.window.size >= 4) prefs.window.take(4) else listOf(state.position.x, state.position.y, state.size.width, state.size.height).map { "${it.value.toInt()}" }
            prefs.window = place + if (max) listOf("max") else emptyList()
            exitApplication()
        }

        Window(::leave, state, title = desk.words.say("app_title"), icon = icon, onPreviewKeyEvent = desk::onKey) {
            val dark = isDark(prefs)
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(900, 560); only.onShow { SwingUtilities.invokeLater(window::raise) } }
            LaunchedEffect(desk.front) { if (desk.front > 0) window.raise() }
            LaunchedEffect(dark) { colorBar(window.windowHandle, dark, (if (dark) Dark else Light).side.toArgb()) }
            Shell(desk, folder, { choosePictures(window, desk.words.say("add_picture")) }) { runCatching { Desktop.getDesktop().open(folder) } }
        }
        for (one in desk.windows) key(one) { NoteWindow(one, icon) }
    }
}
